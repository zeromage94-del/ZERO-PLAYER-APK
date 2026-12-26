package re.muwmix.yuma.download

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.CoroutineWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import kotlinx.coroutines.guava.await
import androidx.work.workDataOf
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import androidx.datastore.preferences.core.edit
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.MonochromeSessionExpiresKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.flaccore.streaming.FlacTrackInfo
import re.muwmix.yuma.flaccore.streaming.LosslessLookupException
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.playback.resolvers.StreamUrl
import re.muwmix.yuma.spotify.AdaptiveLimiter
import re.muwmix.yuma.spotify.MatchPriority
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.models.SpotifySimpleAlbum
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import timber.log.Timber

class FlacDownloadWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val trackKey =
            LibraryCheck.trackIdentity(inputData.getString("title").orEmpty(), inputData.getString("artist").orEmpty())
        val result =
            try {
                InFlightDownloads.shared.withTrack(trackKey) {
                    doDownload().also { if (it is Result.Success) onTrackFinished(trackKey, it) }
                }
            } finally {
                if (currentCoroutineContext().isActive) {
                    cleanUpIfQueueIsEmpty()
                } else {
                    // Num trabalho cancelado toda consulta suspensa falha na hora. A contagem voltava 0 e apagava
                    // a notificação das outras faixas que ainda baixavam. Cancelar a fila para centenas de
                    // trabalhos de uma vez: só o primeiro confere, depois que todos pararam.
                    withContext(kotlinx.coroutines.NonCancellable) {
                        if (stoppedCleanUpPending.compareAndSet(false, true)) {
                            delay(STOPPED_CLEAN_UP_DELAY_MS)
                            stoppedCleanUpPending.set(false)
                            cleanUpIfQueueIsEmpty()
                        }
                    }
                }
            }
        if (result is Result.Success || result is Result.Failure) attemptLedger.clear(id.toString())
        // Falha devolve os dados de entrada + motivo específico: a ação "Tentar de novo" e a fila usam isso.
        return if (result is Result.Failure) {
            val merged =
                androidx.work.Data.Builder()
                    .putAll(inputData)
                    .putAll(result.outputData)
                    .putLong(FlacDownloader.OUT_FINISHED_AT, System.currentTimeMillis())
                    .build()
            Result.failure(merged)
        } else {
            // Arquivo novo no aparelho: o índice/catálogo é atualizado de forma coalescida em onTrackFinished/cleanUp.
            if (result !is Result.Success) return result
            Result.success(
                androidx.work.Data.Builder()
                    .putAll(result.outputData)
                    .putLong(FlacDownloader.OUT_FINISHED_AT, System.currentTimeMillis())
                    .build(),
            )
        }
    }

    /**
     * No Android 12+/17 em background, a notificação foreground pode ficar presa se o último
     * worker não puder iniciar SystemForegroundService: cancela quando a fila zera.
     */
    private suspend fun cleanUpIfQueueIsEmpty() {
        if (countQueuedOthersFresh() != 0) return
        runCatching { NotificationManagerCompat.from(context).cancel(FLAC_DOWNLOAD_NOTIFICATION_ID) }
        if (hasSucceededSinceLastScan.getAndSet(false)) {
            schedulePostFinishRefresh(context.applicationContext, immediate = true)
            // Mantém "Biblioteca > Arquivos locais" sincronizado sem forçar varredura completa a cada 1 faixa.
            runCatching {
                val ep = EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
                ep.localSongScanner().scanIfPermitted(force = false)
            }
        }
    }

    /** Registra o arquivo concluído para o próximo worker da mesma faixa e agenda releitura coalescida do catálogo. */
    private suspend fun onTrackFinished(trackKey: String?, result: Result.Success) {
        val ext = result.outputData.getString(FlacDownloader.OUT_EXT).orEmpty()
        val bytes = result.outputData.getLong(FlacDownloader.OUT_BYTES, 0L)
        val songId = inputData.getString("songId")
        val app = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(app, FlacDownloaderEntryPoint::class.java)
        val duration = songId?.let { id -> entryPoint.database().song(id).first()?.song?.duration } ?: 0
        InFlightDownloads.shared.markFinished(trackKey, bytes, ext, duration)
        FlacQueueState.markFinished(songId)
        hasSucceededSinceLastScan.set(true)
        schedulePostFinishRefresh(app, immediate = false)
    }

    private fun failWithReason(
        reason: FlacDownloader.FlacFailureReason,
        title: String = "",
        detail: String? = null,
    ): Result {
        Timber.tag("FlacDownloadWorker").w(
            "Download falhou [%s] title=%s detail=%s",
            reason.name,
            title.ifBlank { "(unknown)" },
            detail.orEmpty(),
        )
        return Result.failure(
            workDataOf(
                FlacDownloader.OUT_FAILURE_REASON to reason.name,
                FlacDownloader.OUT_FAILURE_DETAIL to detail.orEmpty().take(300),
                FlacDownloader.OUT_HTTP_CODE to lastHttpError,
            ),
        )
    }

    private suspend fun doDownload(): Result = withContext(FlacDownloadDispatcher) {
        val songId = inputData.getString("songId") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val title = inputData.getString("title") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val artist = inputData.getString("artist") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val album = inputData.getString("album") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val allowFallback = inputData.getBoolean(FlacDownloader.KEY_ALLOW_FALLBACK, true)
        val startedAtMs = android.os.SystemClock.elapsedRealtime()

        // Fase 0 (disco, sem rede e sem notificação): destino gravável e faixa já baixada.
        // Validar o armazenamento ANTES de setForeground evita a tempestade de notificações de
        // downloads que iam falhar de qualquer jeito (STORAGE_UNAVAILABLE).
        val prepared = when (val prep = prepare(songId, title, artist, album)) {
            is Preparation.Done -> return@withContext prep.result
            is Preparation.Ready -> prep
        }

        // Fase 1 (rede): aguarda 1 dos slots de rede.
        // Assim que os bytes chegam no .part, o slot de rede é liberado imediatamente para a próxima faixa
        // enquanto a gravação de tags/capa roda no diskWriteSemaphore.
        val netOutcome =
            downloadLimiter.withPermit {
                currentCoroutineContext().ensureActive()
                createNotificationChannel()
                queuedOthers = countQueuedOthers()
                currentTitle = title
                currentArtist = artist
                currentSongId = songId
                setProgress(
                    workDataOf(
                        "active" to true,
                        "done" to 0L,
                        "total" to -1L,
                        "speed" to 0L,
                        "songId" to songId,
                        "title" to title,
                        "artist" to artist,
                    ),
                )
                // Mesmo intervalo global das atualizações de progresso: várias faixas começando juntas
                // faziam o Android descartar notificações ("Package enqueue rate ... Shedding").
                awaitNotificationSlot()
                updateProgressNotification(createForegroundInfo(title))
                // A busca no Qobuz roda DENTRO do slot de download e pelo portão serializado: antes
                // dezenas de workers buscavam ao mesmo tempo e a fila estourava o teto de 180 s.
                val resolved = qobuzGate.run { resolveStream(prepared) }
                val preResolved = PreResolvedStream(resolved, android.os.SystemClock.elapsedRealtime())
                downloadPhaseWithPermit(prepared, title, artist, album, allowFallback, preResolved)
            }
        return@withContext when (netOutcome) {
            is NetworkOutcome.Done -> netOutcome.result
            is NetworkOutcome.FallbackToYouTube -> fallbackToYouTube(netOutcome)
            is NetworkOutcome.ReadyToFinalize -> {
                try {
                    diskWriteSemaphore.withPermit {
                        finalizeDownloadedFile(netOutcome, startedAtMs, allowFallback)
                    }
                } catch (e: CancellationException) {
                    // Interrupção por restrição do WorkManager (ex.: perda temporária de Wi-Fi) enquanto
                    // aguardava o semáforo de disco preserva o .part para retomada; cancelamento do usuário apaga.
                    if (!isStopped || wasCancelledByUser()) {
                        ParallelRangeState.deleteTempAndMeta(netOutcome.tmp)
                    }
                    throw e
                }
            }
        }
    }

    private sealed interface Preparation {
        data class Done(val result: Result) : Preparation
        data class Ready(
            val song: Song,
            val target: AlbumFolder,
            val quality: FlacQuality,
            val entryPoint: FlacDownloaderEntryPoint,
            val lowerQuality: ExistingFlac?,
        ) : Preparation
    }

    /** FLAC íntegro já no aparelho, com menos qualidade do que a pedida nas configurações. */
    private data class ExistingFlac(val bytes: Long, val info: LibraryCheck.FlacInfo, val uri: Uri? = null)

    private sealed interface NetworkOutcome {
        data class Done(val result: Result) : NetworkOutcome
        data class FallbackToYouTube(
            val song: Song,
            val title: String,
            val artist: String,
            val album: String,
            val reason: FlacDownloader.FlacFailureReason,
            val detail: String?,
            val entryPoint: FlacDownloaderEntryPoint,
            /** true só quando toda fonte ligada respondeu que não tem a faixa. */
            val notInCatalog: Boolean = false,
        ) : NetworkOutcome
        data class ReadyToFinalize(
            val song: Song,
            val title: String,
            val artist: String,
            val album: String,
            val baseName: String,
            val tmp: File,
            val target: AlbumFolder,
            val coverArtUrl: String?,
            val prefetchedCover: ByteArray?,
            val prefetchedLyrics: String? = null,
            val trackInfo: FlacTrackInfo?,
            val entryPoint: FlacDownloaderEntryPoint,
            val supersededFlacUri: Uri? = null,
            val requestedQuality: FlacQuality = FlacQuality.HI_RES,
        ) : NetworkOutcome
    }

    /** Marca a faixa e guarda qual arquivo é o dela, para o Local-First tocar mesmo com outros nomes no banco. */
    private suspend fun registerDownloaded(
        entryPoint: FlacDownloaderEntryPoint,
        song: Song,
        title: String,
        artist: String,
        album: String,
        tags: FlacMetadataWriter.Tags? = null,
    ) {
        FlacDownloader.markDownloaded(entryPoint.database(), song.song, tags)
        LocalAudioIndex.remember(
            context = context,
            mediaId = song.song.id,
            title = title,
            artist = artist,
            album = FlacDownloader.folderAlbumName(album, song.song.albumName),
        )
    }

    private suspend fun prepare(
        songId: String,
        title: String,
        artist: String,
        album: String,
    ): Preparation {
        val entryPoint =
            EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
        val saf = entryPoint.safDirectoryManager()

        val storedSong = entryPoint.database().song(songId).first()
        val song =
            withKnownIsrc(
                entryPoint,
                storedSong ?: Song(
                    song = SongEntity(id = songId, title = title, albumName = album),
                    artists = listOf(ArtistEntity(id = artist, name = artist)),
                ),
                persist = storedSong != null,
            )

        // Outro worker acabou de baixar esta mesma faixa (outra playlist/álbum na fila): usa o arquivo dele.
        InFlightDownloads.shared
            .reusable(LibraryCheck.trackIdentity(title, artist), song.song.duration)
            ?.let { done ->
                FlacDownloader.markDownloaded(entryPoint.database(), song.song, null)
                return Preparation.Done(Result.success(workDataOf(FlacDownloader.OUT_BYTES to done.bytes, FlacDownloader.OUT_EXT to done.ext)))
            }

        val folderAlbum = FlacDownloader.folderAlbumName(album, song.song.albumName)
        val quality =
            context.dataStore.getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name).toEnum(FlacQuality.HI_RES)
        // Padrão true: se a faixa já tem FLAC 16-bit íntegro, não rebaixa a playlist inteira de novo.
        val keepExisting16Bit = context.dataStore.getAsync(re.muwmix.yuma.constants.KeepExisting16BitFlacKey, true)
        val requestedBits = if (quality == FlacQuality.CD || keepExisting16Bit) 16 else 24

        // 0) Índice Local-First já tem o arquivo íntegro e legível desta faixa: retorna em O(1) sem varrer pastas.
        LocalAudioIndex.known(context, songId)?.let { indexed ->
            val indexedInfo =
                if (indexed.codec.equals("flac", ignoreCase = true)) {
                    LibraryCheck.FlacInfo(
                        sampleRate = indexed.sampleRateHz ?: 44100,
                        bitsPerSample = indexed.bitsPerSample ?: 16,
                        channels = 2,
                        totalSamples = 1L,
                    )
                } else {
                    null
                }
            val adequate =
                indexedInfo != null && (
                    LibraryCheck.existingIsAdequate(indexedInfo, requestedBits, 44100) ||
                        ExistingDownloadLookup.sourceKnownNoBetter(context, songId, indexedInfo, title, artist)
                )
            if (adequate) {
                FlacDownloader.markDownloaded(entryPoint.database(), song.song, null)
                return Preparation.Done(
                    Result.success(
                        workDataOf(
                            FlacDownloader.OUT_BYTES to indexed.sizeBytes,
                            FlacDownloader.OUT_EXT to indexed.codec.lowercase(),
                        ),
                    ),
                )
            }
        }

        val target = when (val t = DownloadStorage.writeTarget(context, saf, artist, folderAlbum)) {
            is DownloadStorage.Target.Ready -> t.folder
            is DownloadStorage.Target.Unavailable -> {
                showDownloadError()
                return Preparation.Done(failWithReason(FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE, title, t.detail))
            }
        }

        // 1) Já existe a mesma faixa (mesmo com outro nome/acento/feat.), íntegra e com qualidade suficiente?
        // Procura no destino e na pasta legada (Music/YumaPlayer) sem criar nada.
        val folders = (listOf(target) + DownloadStorage.readFolders(context, saf, artist, folderAlbum)).distinctBy { it.key() }
        var lowerQuality: ExistingFlac? = null
        for (folder in folders) {
            val entries = DownloadStorage.recoverInterrupted(folder, folder.entries(), title)
            val flac = DownloadStorage.findHealthyFlac(entries, title)
            if (flac != null) {
                val info = LibraryCheck.parseStreamInfo(flac.second)
                if (LibraryCheck.existingIsAdequate(info, requestedBits, 44100) ||
                    ExistingDownloadLookup.sourceKnownNoBetter(context, songId, info, title, artist)
                ) {
                    registerDownloaded(entryPoint, song, title, artist, album)
                    return Preparation.Done(Result.success(workDataOf(FlacDownloader.OUT_BYTES to flac.first.length, FlacDownloader.OUT_EXT to "flac")))
                }
                // Abaixo do pedido, mas pode ser o melhor que a fonte tem: decide depois de consultá-la.
                if (lowerQuality == null && info != null) lowerQuality = ExistingFlac(flac.first.length, info, flac.first.uri)
            }
        }
        // 1b) A mesma música baixada em outro álbum, em outra raiz ou por uma versão anterior do app.
        if (lowerQuality == null) {
            ExistingDownloadLookup
                .findFlac(context, title, artist, song.song.duration.takeIf { it > 0 }, folderAlbum)
                ?.let { found ->
                    if (LibraryCheck.existingIsAdequate(found.info, requestedBits, 44100) ||
                        ExistingDownloadLookup.sourceKnownNoBetter(context, songId, found.info, title, artist)
                    ) {
                        FlacDownloader.markDownloaded(entryPoint.database(), song.song, null)
                        return Preparation.Done(Result.success(workDataOf(FlacDownloader.OUT_BYTES to found.bytes, FlacDownloader.OUT_EXT to "flac")))
                    }
                    lowerQuality = ExistingFlac(found.bytes, found.info, found.uri)
                }
        }
        return Preparation.Ready(song, target, quality, entryPoint, lowerQuality)
    }

    /**
     * O Qobuz busca primeiro por ISRC. A linha do banco costuma existir sem ele (o insert do lote é
     * IGNORE quando a música já estava salva): vem do pedido ou da correspondência Spotify -> YouTube.
     */
    private fun withKnownIsrc(
        entryPoint: FlacDownloaderEntryPoint,
        song: Song,
        persist: Boolean,
    ): Song {
        if (!song.song.isrc.isNullOrBlank()) return song
        val database = entryPoint.database()
        val isrc =
            inputData.getString(FlacDownloader.KEY_ISRC)?.trim()?.takeIf(String::isNotEmpty)
                ?: runCatching {
                    database.getSpotifyMatchesByYouTubeIds(listOf(song.song.id))
                        .firstNotNullOfOrNull { it.isrc?.trim()?.takeIf(String::isNotEmpty) }
                }.getOrNull()
                ?: return song
        val updated = song.copy(song = song.song.copy(isrc = isrc))
        if (persist) {
            runCatching { database.transaction { update(updated.song) } }
                .onFailure { Timber.tag("FlacDownloadWorker").w(it, "Could not save the ISRC of %s", song.song.id) }
        }
        return updated
    }

    private class PreResolvedStream(val outcome: QobuzRequestGate.Outcome<StreamUrl>, val resolvedAtMs: Long) {
        val url: StreamUrl? get() = (outcome as? QobuzRequestGate.Outcome.Served)?.value
        val trouble: String? get() = (outcome as? QobuzRequestGate.Outcome.Trouble)?.reason
    }

    /** true quando esta tentativa trocou para FLAC 16-bit: o .part da qualidade antiga não serve. */
    private var cdQualityFallback = false

    /** true quando uma fonte ficou sem responder: a faixa pode existir em lossless. */
    private var sourceUnanswered = false

    private val attemptLedger by lazy { DownloadAttemptLedger.of(context) }

    /** null = sem lossless agora; [sourceUnanswered] diz se as fontes chegaram a responder. */
    private suspend fun resolveStream(prepared: Preparation.Ready): StreamUrl? {
        sourceUnanswered = false
        return try {
            requestStream(prepared)
        } catch (e: LosslessLookupException) {
            // Só o que passa sozinho vale nova tentativa: o portão reagenda. O resto segue para a outra fonte.
            if (e.kind == LosslessLookupException.Kind.RETRY_LATER) throw e
            Timber.tag("FlacDownloadWorker").w("Fonte lossless sem resposta para '%s': %s", prepared.song.song.title, e.message)
            sourceUnanswered = true
            null
        }
    }

    private suspend fun requestStream(prepared: Preparation.Ready): StreamUrl? {
        val resolver = prepared.entryPoint.losslessStreamResolver()
        // Visto no aparelho: o CDN do Qobuz manda 1 byte do arquivo 24-bit de uma faixa e fecha a
        // conexão em toda tentativa (paralelo ou conexão única, URL nova a cada vez). O FLAC 16-bit é
        // outro arquivo no CDN: nas últimas tentativas pede ele em vez de cair para o YouTube Music.
        val transferFailures = attemptLedger.failuresOf(id.toString()).transfer
        if (prepared.quality != FlacQuality.CD && transferFailures >= CD_FALLBACK_FROM_FAILURES) {
            resolver.resolveForDownload(prepared.song, FlacQuality.CD)?.let {
                cdQualityFallback = true
                Timber.tag("FlacDownloadWorker").i(
                    "Usando FLAC 16-bit para '%s' (arquivo %s falhou %d vezes no CDN)",
                    prepared.song.song.title,
                    prepared.quality.name,
                    transferFailures,
                )
                return it
            }
        }
        return resolver.resolveForDownload(prepared.song, prepared.quality)
    }

    private fun AlbumFolder.key(): String = when (this) {
        is AlbumFolder.Saf -> "saf:${dir.uri}"
        is AlbumFolder.MediaStoreFolder -> "ms:$relativePath"
        is AlbumFolder.FileFolder -> "file:${dir.absolutePath}"
    }

    private suspend fun downloadPhaseWithPermit(
        prepared: Preparation.Ready,
        title: String,
        artist: String,
        album: String,
        allowFallback: Boolean,
        preResolved: PreResolvedStream,
    ): NetworkOutcome {
        val song = prepared.song
        val entryPoint = prepared.entryPoint
        val baseName = sanitizeFileName(title)

        fun failOrFallback(
            reason: FlacDownloader.FlacFailureReason,
            detail: String?,
            notInCatalog: Boolean = false,
        ): NetworkOutcome =
            if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(reason, allowFallback)) {
                NetworkOutcome.FallbackToYouTube(song, title, artist, album, reason, detail, entryPoint, notInCatalog)
            } else {
                NetworkOutcome.Done(failWithReason(reason, title, detail))
            }

        // 2) URL resolvida antes do slot; se a espera passou da validade segura, resolve de novo.
        // Caminho de download: SEMPRE pelo rate limiter do Qobuz (nunca bypass em lote).
        val fresh =
            if (android.os.SystemClock.elapsedRealtime() - preResolved.resolvedAtMs <= PRE_RESOLVED_MAX_AGE_MS) {
                preResolved
            } else {
                PreResolvedStream(qobuzGate.run { resolveStream(prepared) }, android.os.SystemClock.elapsedRealtime())
            }
        val streamUrl = fresh.url
        val trouble = fresh.trouble
        if (streamUrl == null && trouble != null && canRetryAfterFailure(inTransfer = false)) {
            // Timeout, erro ou portão aberto: o Qobuz está pedindo calma (ou a sessão caiu). Reagenda com o
            // backoff do WorkManager e desce a concorrência, em vez de jogar a playlist inteira no YouTube Music.
            Timber.tag("FlacDownloadWorker").w("Qobuz com problema para '%s' (%s): reagendando", title, trouble)
            downloadLimiter.report(success = false)
            return NetworkOutcome.Done(Result.retry())
        }
        if (streamUrl == null && trouble != null) {
            // Desiste desta vez, mas o Qobuz não disse que a faixa não existe: ela não é marcada como ausente.
            return failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, trouble).also {
                if (it is NetworkOutcome.Done) showDownloadError()
            }
        }
        if (streamUrl == null) {
            // Faixa ausente no catálogo do Qobuz não é sobrecarga de CDN: não derruba a concorrência dos outros downloads.
            val detail = if (sourceUnanswered) "no lossless source answered" else "not found in any lossless source"
            return failOrFallback(FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE, detail, notInCatalog = !sourceUnanswered).also {
                if (it is NetworkOutcome.Done) showDownloadError()
            }
        }

        // A fonte não tem nada melhor do que o arquivo que já está aqui (ex.: 24-bit pedido, faixa só em 16-bit
        // ou servidor comunitário que não declara profundidade maior que 16-bit).
        val existing = prepared.lowerQuality
        val sourceReportedNoBetter =
            existing != null && (
                LibraryCheck.sourceIsNoBetter(existing.info, streamUrl.bitsPerSample, streamUrl.sampleRateHz) ||
                    (streamUrl.bitsPerSample == null && existing.info.bitsPerSample >= 16)
            )
        if (existing != null && sourceReportedNoBetter) {
            // Com o FLAC 16-bit de recurso, o stream não diz o que a fonte tem de melhor: lembrar disso
            // faria pedidos Hi-Res futuros aceitarem o 16-bit para sempre.
            if (!cdQualityFallback && prepared.quality != FlacQuality.CD) {
                ExistingDownloadLookup.rememberSourceQuality(
                    context,
                    song.song.id,
                    streamUrl.bitsPerSample ?: existing.info.bitsPerSample,
                    streamUrl.sampleRateHz ?: existing.info.sampleRate,
                    title = title,
                    artist = artist,
                )
            }
            registerDownloaded(entryPoint, song, title, artist, album)
            return NetworkOutcome.Done(
                Result.success(workDataOf(FlacDownloader.OUT_BYTES to existing.bytes, FlacDownloader.OUT_EXT to "flac")),
            )
        }

        // 3) Arquivo temporário: na própria pasta quando é arquivo comum; em SAF/MediaStore, no cache externo.
        val tmpDir =
            (prepared.target as? AlbumFolder.FileFolder)?.dir
                ?: File(context.externalCacheDir ?: context.cacheDir, "flac_download").apply { mkdirs() }
        val tmp = File(tmpDir, ".${id}.part")
        if (cdQualityFallback) ParallelRangeState.deleteTempAndMeta(tmp)
        // Se um .part (linear ou paralelo com .meta) sobreviveu a uma queda de Wi-Fi (< 30 min), reaproveita via HTTP Range.
        if (tmp.exists() && (System.currentTimeMillis() - tmp.lastModified() > PART_RESUME_MAX_AGE_MS || tmp.length() == 0L)) {
            ParallelRangeState.deleteTempAndMeta(tmp)
        }
        val resumeFingerprint =
            ParallelRangeState.fingerprintFor(
                songId = song.song.id,
                qualityTag = prepared.quality.name,
                bitsPerSample = streamUrl.bitsPerSample,
                sampleRateHz = streamUrl.sampleRateHz,
                origin = streamUrl.origin,
            )
        val resolvedCoverUrl = streamUrl.coverArtUrl ?: song.song.thumbnailUrl
        val primaryArtist =
            song.artists.map { it.name }.firstOrNull { it.isNotBlank() } ?: artist
        return try {
            val (dlResult, prefetchedCover, prefetchedLyrics) =
                coroutineScope {
                    // Baixa capa e letra em paralelo com o áudio (fora do diskWriteSemaphore):
                    // nenhuma requisição de rede (capa ou LrcLib) segura slot de escrita em disco.
                    val coverDeferred = async(FlacDownloadDispatcher) { fetchCover(resolvedCoverUrl) }
                    val lyricsDeferred = async(FlacDownloadDispatcher) {
                        FlacLyricsSidecar.fetchLyrics(
                            database = entryPoint.database(),
                            songId = song.song.id,
                            title = song.song.title.ifBlank { title },
                            artist = primaryArtist,
                            durationSeconds = song.song.duration,
                        )
                    }
                    val res = downloadResilient(streamUrl.url, tmp, resumeFingerprint)
                    val cover =
                        if (res == DlResult.OK) {
                            runCatching { coverDeferred.await() }.getOrNull()
                        } else {
                            coverDeferred.cancel()
                            null
                        }
                    val lyrics =
                        if (res == DlResult.OK) {
                            runCatching {
                                withTimeoutOrNull(LYRICS_AWAIT_GRACE_MS) { lyricsDeferred.await() }
                            }.getOrNull().also {
                                if (lyricsDeferred.isActive) lyricsDeferred.cancel()
                            }
                        } else {
                            lyricsDeferred.cancel()
                            null
                        }
                    Triple(res, cover, lyrics)
                }
            // Pedido em qualidade CD também não diz nada sobre o Hi-Res da fonte.
            if (dlResult == DlResult.OK && !cdQualityFallback && prepared.quality != FlacQuality.CD) {
                // Baixado o melhor que o Qobuz tem: a próxima vez não precisa perguntar de novo.
                // O FLAC 16-bit de recurso (CDN falhando no arquivo Hi-Res) não conta: um próximo
                // pedido Hi-Res deve tentar o 24-bit de novo.
                ExistingDownloadLookup.rememberSourceQuality(
                    context,
                    song.song.id,
                    streamUrl.bitsPerSample,
                    streamUrl.sampleRateHz,
                    title = title,
                    artist = artist,
                )
            }
            when (dlResult) {
                DlResult.OK -> NetworkOutcome.ReadyToFinalize(
                    song = song,
                    title = title,
                    artist = artist,
                    album = album,
                    baseName = baseName,
                    tmp = tmp,
                    target = prepared.target,
                    coverArtUrl = resolvedCoverUrl,
                    prefetchedCover = prefetchedCover,
                    prefetchedLyrics = prefetchedLyrics,
                    trackInfo = streamUrl.trackInfo,
                    entryPoint = entryPoint,
                    supersededFlacUri = prepared.lowerQuality?.uri,
                    requestedQuality = prepared.quality,
                )
                DlResult.RETRY -> {
                    if (canRetryAfterFailure(inTransfer = true)) {
                        // Preserva .part (e .part.meta paralelo, se houver) para retomar quando a rede voltar.
                        NetworkOutcome.Done(Result.retry())
                    } else {
                        ParallelRangeState.deleteTempAndMeta(tmp)
                        failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, "max retries reached").also {
                            if (it is NetworkOutcome.Done) showDownloadError()
                        }
                    }
                }
                DlResult.FAIL -> {
                    ParallelRangeState.deleteTempAndMeta(tmp)
                    if (lastHttpError == 401 && streamUrl.origin.startsWith("community:monochrome")) {
                        runCatching {
                            context.dataStore.edit { prefs ->
                                prefs.remove(MonochromeSessionTokenKey)
                                prefs.remove(MonochromeSessionExpiresKey)
                            }
                        }
                    }
                    failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, "http failure (code=$lastHttpError, origin=${streamUrl.origin})").also {
                        if (it is NetworkOutcome.Done) showDownloadError()
                    }
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            if (canRetryAfterFailure(inTransfer = true)) {
                NetworkOutcome.Done(Result.retry())
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
                failOrFallback(FlacDownloader.FlacFailureReason.TIMEOUT, e.message).also {
                    if (it is NetworkOutcome.Done) showDownloadError()
                }
            }
        } catch (e: IOException) {
            if (e.isStorageFull()) {
                ParallelRangeState.deleteTempAndMeta(tmp)
                showDownloadError()
                NetworkOutcome.Done(failWithReason(FlacDownloader.FlacFailureReason.STORAGE_FULL, title, e.message))
            } else if (canRetryAfterFailure(inTransfer = true)) {
                NetworkOutcome.Done(Result.retry())
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
                failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, e.message).also {
                    if (it is NetworkOutcome.Done) showDownloadError()
                }
            }
        } catch (e: CancellationException) {
            // Se o cancelamento veio de restrição do WorkManager (ex.: queda de Wi-Fi), mantém .part/.part.meta
            // para retomar via Range na próxima tentativa; cancelamento explícito do usuário descarta tudo.
            // isStopped é true nos dois casos: o que separa é o estado CANCELLED, gravado antes da parada.
            if (!isStopped || wasCancelledByUser()) ParallelRangeState.deleteTempAndMeta(tmp)
            throw e
        } catch (e: Exception) {
            ParallelRangeState.deleteTempAndMeta(tmp)
            failOrFallback(
                FlacDownloader.FlacFailureReason.NETWORK_ERROR,
                "${e.javaClass.simpleName}: ${e.message.orEmpty()}",
            ).also {
                if (it is NetworkOutcome.Done) showDownloadError()
            }
        }
    }

    /** Registra mais uma falha deste download e diz se ainda vale tentar de novo. */
    private fun canRetryAfterFailure(inTransfer: Boolean): Boolean =
        attemptLedger.record(id.toString(), inTransfer).total <= MAX_NETWORK_ATTEMPTS

    /** true quando este trabalho foi cancelado (pelo usuário/app), e não parado por restrição ou pausa da fila. */
    private suspend fun wasCancelledByUser(): Boolean =
        withContext(kotlinx.coroutines.NonCancellable) {
            if (FlacQueueState.isPausedFor(inputData.getString("songId"))) {
                return@withContext false
            }
            runCatching {
                WorkManager.getInstance(context).getWorkInfoById(id).await()?.state == WorkInfo.State.CANCELLED
            }.getOrDefault(false)
        }

    /**
     * Quando o Qobuz falha (faixa ausente no catálogo, bloqueio regional ou erro de rede após
     * retentativas), encaminha o download para o YouTube Music fora do semáforo do Qobuz.
     */
    private suspend fun fallbackToYouTube(outcome: NetworkOutcome.FallbackToYouTube): Result {
        val database = outcome.entryPoint.database()
        val rawId = outcome.song.song.id
        val resolvedMetadata =
            when {
                DownloadFallbackPolicy.isDirectYouTubeId(rawId) -> null
                SpotifyPlaceholders.isPlaceholder(rawId) -> {
                    try {
                        SpotifyPlaceholders.resolve(rawId, database, priority = MatchPriority.USER_BATCH, force = true)
                            ?: run {
                                val fallbackTrack =
                                    SpotifyTrack(
                                        id = rawId,
                                        name = outcome.title,
                                        artists = listOf(SpotifySimpleArtist(id = null, name = outcome.artist)),
                                        album = outcome.album.takeIf { it.isNotBlank() }?.let { SpotifySimpleAlbum(id = "", name = it) },
                                        durationMs = outcome.song.song.duration.takeIf { it > 0 }?.times(1000) ?: 0,
                                        explicit = outcome.song.song.explicit,
                                    )
                                SpotifyPlaybackResolver.resolveToMetadata(fallbackTrack, database, MatchPriority.USER_BATCH)
                                    ?: run {
                                        // Segunda tentativa com título normalizado (remove enfeites/remaster/mix que atrapalham a busca no YT).
                                        val cleaned = LibraryCheck.normalizedKey(outcome.title)
                                        if (cleaned.isNotBlank() && !cleaned.equals(outcome.title.trim(), ignoreCase = true)) {
                                            SpotifyPlaybackResolver.resolveToMetadata(
                                                fallbackTrack.copy(name = cleaned),
                                                database,
                                                MatchPriority.USER_BATCH,
                                            )
                                        } else {
                                            null
                                        }
                                    }
                            }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.tag("FlacDownloadWorker").w(e, "Fallback YouTube match falhou para '%s'", outcome.title)
                        null
                    }
                }
                else -> null
            }

        val youtubeId =
            when {
                DownloadFallbackPolicy.isDirectYouTubeId(rawId) -> rawId
                resolvedMetadata != null && DownloadFallbackPolicy.isDirectYouTubeId(resolvedMetadata.id) -> resolvedMetadata.id
                else -> null
            }

        if (youtubeId == null) {
            showDownloadError()
            return failWithReason(outcome.reason, outcome.title, outcome.detail)
        }

        return try {
            if (resolvedMetadata != null) {
                database.withTransaction { insert(resolvedMetadata) }
            }
            if (outcome.notInCatalog) {
                DownloadFallbackGuard.markLosslessUnavailable(rawId, outcome.title, outcome.artist, context)
                if (youtubeId != rawId) {
                    DownloadFallbackGuard.markLosslessUnavailable(youtubeId, outcome.title, outcome.artist, context)
                }
            }
            // Mantém o selo/registro de fallback consistente mesmo se a faixa já estava concluída no YouTube.
            DownloadFallbackGuard.markFallbackToYouTube(youtubeId, context)
            val alreadyCompleted = outcome.entryPoint.downloadUtil().completedDownloadIds.value.contains(youtubeId)
            if (!alreadyCompleted) {
                val request =
                    DownloadRequest
                        .Builder(youtubeId, youtubeId.toUri())
                        .setCustomCacheKey(youtubeId)
                        .setData(outcome.title.toByteArray())
                        .build()
                DownloadService.sendAddDownload(context, ExoDownloadService::class.java, request, false)
            }
            Timber.tag("FlacDownloadWorker").w(
                "Fallback Qobuz -> YouTube Music para '%s' (songId=%s -> ytId=%s, motivo=%s, detalhe=%s)",
                outcome.title,
                rawId,
                youtubeId,
                outcome.reason.name,
                outcome.detail.orEmpty(),
            )
            FlacBatchSummaryTracker.recordYoutubeFallback()
            maybeShowBatchSummary()
            Result.success(
                workDataOf(
                    FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE,
                    FlacDownloader.OUT_FALLBACK_ID to youtubeId,
                    FlacDownloader.OUT_EXT to "youtube",
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("FlacDownloadWorker").w(e, "Fallback YouTube Music falhou ao enfileirar '%s'", outcome.title)
            showDownloadError()
            failWithReason(outcome.reason, outcome.title, outcome.detail)
        }
    }

    private suspend fun finalizeDownloadedFile(
        ready: NetworkOutcome.ReadyToFinalize,
        startedAtMs: Long,
        allowFallback: Boolean,
    ): Result {
        val song = ready.song
        val title = ready.title
        val artist = ready.artist
        val album = ready.album
        val baseName = ready.baseName
        val tmp = ready.tmp
        val target = ready.target
        val entryPoint = ready.entryPoint
        var fileSaved = false
        var preservePart = false
        var savedBytes = 0L
        var savedExt = "flac"
        var actualBitsPerSample = 16
        return try {
            // 4) Confere o que chegou: FLAC nativo íntegro recebe tags + capa; outro formato não é chamado de FLAC.
            val header = readHeader { tmp.inputStream() }
            val container = FlacMetadataWriter.sniffContainer(header)
            if (container == "flac" && !LibraryCheck.isHealthy(tmp.length(), header)) {
                if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(FlacDownloader.FlacFailureReason.CORRUPT_FILE, allowFallback)) {
                    return fallbackToYouTube(
                        NetworkOutcome.FallbackToYouTube(
                            song, title, artist, album, FlacDownloader.FlacFailureReason.CORRUPT_FILE, "flac header/size invalid", entryPoint,
                        ),
                    )
                }
                showDownloadError()
                return failWithReason(FlacDownloader.FlacFailureReason.CORRUPT_FILE, title, "flac header/size invalid")
            }
            if (container == "mp3" && tmp.length() < LibraryCheck.MIN_AUDIO_BYTES) {
                if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(FlacDownloader.FlacFailureReason.CORRUPT_FILE, allowFallback)) {
                    return fallbackToYouTube(
                        NetworkOutcome.FallbackToYouTube(
                            song, title, artist, album, FlacDownloader.FlacFailureReason.CORRUPT_FILE, "mp3 truncated", entryPoint,
                        ),
                    )
                }
                showDownloadError()
                return failWithReason(FlacDownloader.FlacFailureReason.CORRUPT_FILE, title, "mp3 truncated")
            }
            if (container == "desconhecido") {
                if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(FlacDownloader.FlacFailureReason.INVALID_FORMAT, allowFallback)) {
                    return fallbackToYouTube(
                        NetworkOutcome.FallbackToYouTube(
                            song, title, artist, album, FlacDownloader.FlacFailureReason.INVALID_FORMAT, "non-audio container", entryPoint,
                        ),
                    )
                }
                showDownloadError()
                return failWithReason(FlacDownloader.FlacFailureReason.INVALID_FORMAT, title, "non-audio container")
            }
            val ext = if (container == "flac") "flac" else container
            savedExt = ext
            actualBitsPerSample =
                if (container == "flac") {
                    runCatching {
                        tmp.inputStream().use { inp ->
                            val buf = ByteArray(42)
                            if (inp.read(buf) == 42) LibraryCheck.parseStreamInfo(buf)?.bitsPerSample else null
                        }
                    }.getOrNull() ?: 16
                } else {
                    16
                }
            val mime = when (ext) {
                "flac" -> "audio/flac"
                "m4a" -> "audio/mp4"
                "ogg" -> "audio/ogg"
                else -> "audio/mpeg"
            }
            val taggable = container == "flac"
            // Capa e letra já foram obtidas em paralelo fora do diskWriteSemaphore (zero I/O de rede aqui).
            val cover = if (taggable) ready.prefetchedCover else null
            val artists = song.artists.map { it.name }.filter { it.isNotBlank() }.ifEmpty { listOf(artist) }
            val embeddedLyrics = if (container == "flac") ready.prefetchedLyrics else null
            val tags = FlacMetadataWriter.Tags(
                title = song.song.title.ifBlank { title },
                artists = artists,
                album = song.song.albumName ?: album.takeIf { it.isNotBlank() },
                date = song.song.year?.toString(),
                isrc = song.song.isrc,
                albumArtist = artist.takeIf { it.isNotBlank() } ?: artists.firstOrNull(),
                trackNumber = inputData.getInt(FlacDownloader.KEY_TRACK_NUMBER, 0).takeIf { it > 0 }?.toString(),
                discNumber = inputData.getInt(FlacDownloader.KEY_DISC_NUMBER, 0).takeIf { it > 0 }?.toString(),
                lyrics = embeddedLyrics,
            ).completedWith(ready.trackInfo)

            // Substitui o arquivo existente da mesma faixa e só apaga o antigo depois que o novo foi gravado:
            // até lá ele fica com outro nome, para o novo não virar "Nome (1).flac", e volta se falhar.
            val replaced =
                when (container) {
                    "flac" -> {
                        val existing = target.entries()
                        LibraryCheck.findExisting(title, existing.map { it.name })
                            ?.let { name -> existing.firstOrNull { it.name == name } }
                    }
                    "mp3" -> target.entries().firstOrNull { LibraryCheck.isMp3Of(title, it.name) }
                    else -> null
                }
            val setAside = replaced?.let { target.rename(it, FlacReplacement.setAsideName(it.name)) }
            if (replaced != null && setAside == null) {
                Timber.tag("FlacDownloadWorker").w("Não deu para renomear '%s'; apagando antes de gravar o novo", replaced.name)
                target.delete(replaced)
            }
            val saved = try {
                (target as? AlbumFolder.FileFolder)
                    ?.takeIf { !taggable }
                    ?.moveInto(tmp, baseName, ext, mime)
                    ?: DownloadStorage.writeWithFallback(
                        context = context,
                        target = target,
                        artist = artist,
                        album = FlacDownloader.folderAlbumName(album, song.song.albumName),
                        baseName = baseName,
                        ext = ext,
                        mime = mime,
                    ) { o -> writeFinal(tmp, o, container, tags, cover) }
            } catch (e: Exception) {
                if (replaced != null && setAside != null && target.rename(setAside, replaced.name) == null) {
                    Timber.tag("FlacDownloadWorker").w("Não deu para restaurar '%s' (ficou como '%s')", replaced.name, setAside.name)
                }
                throw e
            }
            // Ponto de não-retorno: o arquivo final íntegro já está gravado no destino.
            // A partir daqui nenhuma falha secundária (DB/catálogo/sidecar/limpeza) pode classificar o
            // arquivo como CORRUPT_FILE nem disparar fallback desnecessário para o YouTube Music.
            fileSaved = true
            savedBytes = saved.bytes.takeIf { it > 0L } ?: tmp.takeIf { it.exists() }?.length() ?: 0L
            runCatching { setAside?.let { target.delete(it) } }
            ParallelRangeState.deleteTempAndMeta(tmp)

            runCatching { registerDownloaded(entryPoint, song, title, artist, album, tags) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    Timber.tag("FlacDownloadWorker").w(err, "Falha pós-salvamento ao registrar '%s' no banco", title)
                }
            if (ext == "flac") {
                runCatching {
                    val newFlacInfo = LibraryCheck.parseStreamInfo(header)
                    // Grava a qualidade REAL lida do cabeçalho STREAMINFO (servidores comunitários/Monochrome
                    // muitas vezes não informam bitsPerSample na API, o que fazia playlists rebaixarem 16-bit eternamente).
                    if (newFlacInfo != null && !cdQualityFallback && ready.requestedQuality != FlacQuality.CD) {
                        ExistingDownloadLookup.rememberSourceQuality(
                            context = context,
                            songId = song.song.id,
                            bits = newFlacInfo.bitsPerSample,
                            rate = newFlacInfo.sampleRate,
                            title = title,
                            artist = artist,
                        )
                        if (!tags.title.isNullOrBlank() && tags.title != title) {
                            ExistingDownloadLookup.rememberSourceQuality(
                                context = context,
                                songId = song.song.id,
                                bits = newFlacInfo.bitsPerSample,
                                rate = newFlacInfo.sampleRate,
                                title = tags.title,
                                artist = tags.artists.joinToString(", ").ifBlank { artist },
                            )
                        }
                    }
                    DownloadFallbackGuard.clearLosslessUnavailable(song.song.id, title, artist, context)
                    val savedCanonical = LibraryCheck.canonicalMediaKey(saved.uri.toString())
                    val folderAlbum = FlacDownloader.folderAlbumName(album, song.song.albumName)
                    var removedAnySuperseded = false

                    // 1) Remove qualquer MP3 antigo da mesma faixa na pasta de destino e pastas legadas.
                    val readFolders =
                        (listOf(target) + DownloadStorage.readFolders(context, entryPoint.safDirectoryManager(), artist, folderAlbum))
                            .distinctBy { it.key() }
                    for (folder in readFolders) {
                        val mp3Matches = folder.entries().filter { LibraryCheck.isMp3Of(title, it.name) }
                        for (mp3 in mp3Matches) {
                            if (folder.delete(mp3)) {
                                removedAnySuperseded = true
                                Timber.tag("FlacDownloadWorker").i("MP3 antigo removido após upgrade para FLAC: '%s'", mp3.name)
                            }
                        }
                    }

                    // 2) Remove FLAC 16-bit/qualidade inferior e MP3 da mesma música em OUTRAS pastas (ex.: outro álbum/raiz).
                    val superseded =
                        ExistingDownloadLookup.findSupersededCopies(
                            context = context,
                            title = title,
                            artist = artist,
                            durationSec = song.song.duration.takeIf { it > 0 },
                            album = folderAlbum,
                            newFlacInfo = newFlacInfo,
                            savedUri = saved.uri,
                        )
                    val urisToDelete = LinkedHashSet<Uri>().apply {
                        ready.supersededFlacUri
                            ?.takeIf { LibraryCheck.canonicalMediaKey(it.toString()) != savedCanonical }
                            ?.let(::add)
                        addAll(superseded.lowerFlacUris)
                        addAll(superseded.mp3Uris)
                    }
                    for (oldUri in urisToDelete) {
                        if (FlacDownloader.deleteUriDirectly(context, oldUri)) {
                            removedAnySuperseded = true
                            Timber.tag("FlacDownloadWorker").i("Cópia inferior (16-bit/MP3) removida após upgrade para FLAC: %s", oldUri)
                        }
                    }

                    // 3) Remove cópia antiga do YouTube Music (tanto por song.id quanto pelo youtubeId mapeado do Spotify/catálogo).
                    val candidateYtIds = LinkedHashSet<String>().apply {
                        if (DownloadFallbackPolicy.isDirectYouTubeId(song.song.id)) add(song.song.id)
                        if (SpotifyPlaceholders.isPlaceholder(song.song.id)) {
                            val cleanSpId = re.muwmix.yuma.utils.LikeSourceResolver.extractCleanSpotifyId(song.song.id)
                            val lookupKeys = listOfNotNull(cleanSpId, song.song.id).distinct()
                            runCatching { entryPoint.database().getSpotifyMatches(lookupKeys) }
                                .getOrNull()
                                ?.forEach { match ->
                                    if (DownloadFallbackPolicy.isDirectYouTubeId(match.youtubeId)) add(match.youtubeId)
                                }
                        }
                        addAll(superseded.youtubeIds)
                    }
                    val hadFallbackBadge =
                        DownloadFallbackGuard.hasFallbackBadge(song.song.id, context) ||
                            candidateYtIds.any { DownloadFallbackGuard.hasFallbackBadge(it, context) }
                    DownloadFallbackGuard.clearBadge(song.song.id, context)
                    candidateYtIds.forEach { DownloadFallbackGuard.clearBadge(it, context) }

                    val removeYoutubeOnUpgrade =
                        re.muwmix.yuma.utils.PreferenceStore.get(
                            re.muwmix.yuma.constants.RemoveYoutubeCopyAfterFlacUpgradeKey,
                        ) ?: true
                    if (removeYoutubeOnUpgrade && candidateYtIds.isNotEmpty()) {
                        val completedYt = entryPoint.downloadUtil().completedDownloadIds.value
                        for (ytId in candidateYtIds) {
                            if (ytId in completedYt || hadFallbackBadge) {
                                runCatching {
                                    DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, ytId, false)
                                    removedAnySuperseded = true
                                    Timber.tag("FlacDownloadWorker").i(
                                        "Cópia YouTube removida após upgrade para FLAC: '%s' (ytId=%s)",
                                        title,
                                        ytId,
                                    )
                                }
                            }
                        }
                    }
                    if (removedAnySuperseded) {
                        ExistingDownloadLookup.refreshCatalog(context)
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    Timber.tag("FlacDownloadWorker").w(err, "Falha pós-salvamento ao limpar cópias antigas de '%s'", title)
                }
                // Sidecar .lrc gravado direto do texto já buscado em paralelo (sem nova chamada HTTP ao LrcLib).
                runCatching {
                    FlacLyricsSidecar.saveResolvedSidecar(
                        target = target,
                        baseName = baseName,
                        resolvedLyrics = embeddedLyrics,
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    Timber.tag("FlacDownloadWorker").w(err, "Falha pós-salvamento ao gravar .lrc de '%s'", title)
                }
            }
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAtMs
            Timber.tag("DownloadBench").i(
                "saved '%s' %s %d bytes in %d ms (%.2f MB/s)",
                title, ext, savedBytes, elapsedMs, savedBytes / 1_048_576.0 / (elapsedMs.coerceAtLeast(1) / 1000.0),
            )
            // Numa playlist inteira um aviso por faixa vira centenas de Toasts: com outras na fila,
            // o progresso fica na notificação e na tela de downloads.
            if (queuedOthers == 0) {
                runCatching {
                    withContext(Dispatchers.Main) {
                        val msg = context.getString(R.string.flac_download_saved, saved.displayPath) +
                            if (container != "flac") " (${ext.uppercase()})" else ""
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            if (ext == "flac") {
                FlacBatchSummaryTracker.recordFlac(savedBytes)
            } else {
                FlacBatchSummaryTracker.recordMp3(savedBytes)
            }
            runCatching { maybeShowBatchSummary() }
            Result.success(
                androidx.work.workDataOf(
                    FlacDownloader.OUT_BYTES to savedBytes,
                    FlacDownloader.OUT_EXT to ext,
                    FlacDownloader.OUT_BITS_PER_SAMPLE to actualBitsPerSample,
                ),
            )
        } catch (e: IOException) {
            if (fileSaved) {
                Timber.tag("FlacDownloadWorker").w(e, "Erro de I/O pós-salvamento para '%s' (arquivo já salvo)", title)
                return Result.success(
                    androidx.work.workDataOf(
                        FlacDownloader.OUT_BYTES to savedBytes,
                        FlacDownloader.OUT_EXT to savedExt,
                        FlacDownloader.OUT_BITS_PER_SAMPLE to actualBitsPerSample,
                    ),
                )
            }
            // Queda de conexão / disco: retenta (com backoff do WorkManager) até um limite,
            // preservando o .part já baixado quando não falta espaço. Sem espaço livre, falha na hora.
            if (e.isStorageFull()) {
                showDownloadError()
                failWithReason(FlacDownloader.FlacFailureReason.STORAGE_FULL, title, e.message)
            } else if (canRetryAfterFailure(inTransfer = false)) {
                preservePart = true
                Result.retry()
            } else {
                showDownloadError()
                failWithReason(FlacDownloader.FlacFailureReason.WRITE_ERROR, title, e.message ?: e.javaClass.simpleName)
            }
        } catch (e: CancellationException) {
            // Se o worker foi interrompido por restrição (ex.: perda temporária de Wi-Fi) antes de gravar
            // o arquivo final, preserva o .part para retomada; cancelamento explícito do usuário descarta.
            if (!fileSaved && isStopped && !wasCancelledByUser()) {
                preservePart = true
            }
            throw e
        } catch (e: FlacMetadataWriter.InvalidFlacException) {
            if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(FlacDownloader.FlacFailureReason.CORRUPT_FILE, allowFallback)) {
                fallbackToYouTube(
                    NetworkOutcome.FallbackToYouTube(
                        song, title, artist, album, FlacDownloader.FlacFailureReason.CORRUPT_FILE, e.message, entryPoint,
                    ),
                )
            } else {
                showDownloadError()
                failWithReason(FlacDownloader.FlacFailureReason.CORRUPT_FILE, title, e.message ?: "InvalidFlacException")
            }
        } catch (e: SecurityException) {
            if (fileSaved) {
                Timber.tag("FlacDownloadWorker").w(e, "SecurityException pós-salvamento para '%s' (arquivo já salvo)", title)
                return Result.success(
                    androidx.work.workDataOf(
                        FlacDownloader.OUT_BYTES to savedBytes,
                        FlacDownloader.OUT_EXT to savedExt,
                        FlacDownloader.OUT_BITS_PER_SAMPLE to actualBitsPerSample,
                    ),
                )
            }
            showDownloadError()
            failWithReason(FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE, title, e.message ?: "SecurityException")
        } catch (e: Exception) {
            if (fileSaved) {
                Timber.tag("FlacDownloadWorker").w(e, "Erro pós-salvamento para '%s' (arquivo FLAC já salvo)", title)
                return Result.success(
                    androidx.work.workDataOf(
                        FlacDownloader.OUT_BYTES to savedBytes,
                        FlacDownloader.OUT_EXT to savedExt,
                        FlacDownloader.OUT_BITS_PER_SAMPLE to actualBitsPerSample,
                    ),
                )
            }
            if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(FlacDownloader.FlacFailureReason.CORRUPT_FILE, allowFallback)) {
                fallbackToYouTube(
                    NetworkOutcome.FallbackToYouTube(
                        song,
                        title,
                        artist,
                        album,
                        FlacDownloader.FlacFailureReason.CORRUPT_FILE,
                        "${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                        entryPoint,
                    ),
                )
            } else {
                showDownloadError()
                failWithReason(FlacDownloader.FlacFailureReason.UNKNOWN, title, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
        } finally {
            if (!preservePart) {
                ParallelRangeState.deleteTempAndMeta(tmp)
            }
        }
    }

    private enum class DlResult { OK, RETRY, FAIL }

    /** Último código de erro HTTP do servidor do Qobuz nesta tentativa; 0 = nenhum. */
    private var lastHttpError: Int = 0

    private var currentTitle: String = ""
    private var currentArtist: String = ""
    private var currentSongId: String = ""
    private var queuedOthers: Int = 0

    /** Copia o stream atualizando progresso local (500ms) e notificação foreground limitada globalmente (evita shedding do Android). */
    private suspend fun copyWithProgress(input: InputStream, out: OutputStream, start: Long, total: Long) {
        val buf = ByteArray(256 * 1024)
        var done = start
        var lastUiAt = 0L
        var lastFgAt = System.nanoTime()
        var lastBytes = start
        var lastSpeedAt = System.nanoTime()
        var speed = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            val now = System.nanoTime()
            if (now - lastUiAt >= 500_000_000L) {
                val dt = (now - lastSpeedAt).coerceAtLeast(1L)
                speed = (done - lastBytes) * 1_000_000_000L / dt
                lastBytes = done
                lastSpeedAt = now
                lastUiAt = now
                setProgress(
                    workDataOf(
                        "active" to true,
                        "done" to done,
                        "total" to total,
                        "speed" to speed,
                        "songId" to currentSongId,
                        "title" to currentTitle,
                        "artist" to currentArtist,
                    ),
                )
                val lastGlobal = lastForegroundNotifyNs.get()
                if (shouldEmitForegroundUpdate(now, lastFgAt, lastGlobal) &&
                    lastForegroundNotifyNs.compareAndSet(lastGlobal, now)
                ) {
                    lastFgAt = now
                    updateProgressNotification(createForegroundInfo(currentTitle, done, total, speed))
                }
            }
        }
    }

    /** Quantos outros downloads FLAC estão na fila (cache curto de 2s e WorkQuery filtrada por estado ativo). */
    private suspend fun countQueuedOthers(): Int {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastQueueCountAtMs < 2_000L) return cachedQueueCount
        val count = countQueuedOthersFresh()
        cachedQueueCount = count
        lastQueueCountAtMs = now
        return count
    }

    /** Consulta direta filtrada por estado ativo (sem carregar histórico SUCCEEDED/CANCELLED). */
    private suspend fun countQueuedOthersFresh(): Int =
        runCatching {
            WorkManager.getInstance(context).getWorkInfos(ACTIVE_WORK_QUERY).await()
                .count { it.id != id && !it.state.isFinished }
        }.getOrDefault(0)

    @SuppressLint("MissingPermission")
    private suspend fun maybeShowBatchSummary(): Boolean {
        val remaining = countQueuedOthersFresh()
        val summary = FlacBatchSummaryTracker.consumeIfBatchFinished(remaining) ?: return false
        createNotificationChannel()
        val nm = NotificationManagerCompat.from(context)
        runCatching { nm.cancel(FLAC_DOWNLOAD_NOTIFICATION_ID) }
        // Consolida falha final + resumo do lote em uma única notificação coerente.
        runCatching { nm.cancel(FAILED_SUMMARY_ID) }
        if (!nm.areNotificationsEnabled()) return true
        val detail =
            FlacBatchSummaryTracker.formatLine(
                summary = summary,
                flacLabel = { n -> context.getString(R.string.flac_batch_summary_flac, n) },
                mp3Label = { n -> context.getString(R.string.flac_batch_summary_mp3, n) },
                fallbackLabel = { n -> context.getString(R.string.flac_batch_summary_youtube_fallback, n) },
                failedLabel = { n -> context.getString(R.string.flac_batch_summary_failed, n) },
            )
        val targetTab = if (summary.failedCount > 0) DownloadLibraryTab.PROGRESS else DownloadLibraryTab.DOWNLOADED
        val builder =
            NotificationCompat.Builder(context, "download")
                .setContentTitle(context.getString(R.string.flac_batch_summary_title))
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setSmallIcon(if (summary.failedCount > 0 && summary.flacCount == 0 && summary.fallbackYoutubeCount == 0) R.drawable.error else R.drawable.download)
                .setContentIntent(createDownloadsPendingIntent(context, targetTab))
                .setAutoCancel(true)
        if (summary.failedCount > 0) {
            val retryIntent =
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, FlacRetryReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            builder.addAction(R.drawable.download, context.getString(R.string.flac_notif_retry_failed), retryIntent)
        }
        awaitNotificationSlot()
        nm.notify(BATCH_SUMMARY_NOTIFICATION_ID, builder.build())
        return true
    }

    private suspend fun countFailed(): Int =
        runCatching {
            WorkManager.getInstance(context).getWorkInfos(FAILED_WORK_QUERY).await().size
        }.getOrDefault(0)

    /**
     * Tenta download paralelo multi-segmento (2 conexões HTTP Range simultâneas) quando o servidor
     * anuncia Accept-Ranges: bytes e o arquivo tem >= 2 MB. Satura conexões Wi-Fi 5GHz >200 Mbps
     * mesmo quando o CDN limita a velocidade por conexão TCP individual.
     */
    private class ParallelRangeUnsupported(message: String) : IOException(message)

    /** Erro HTTP terminal (401/403/404/410): não faz sentido repetir no modo linear. */
    private class TerminalHttpException(val code: Int) : IOException("Terminal HTTP $code")

    private suspend fun tryParallelRangeDownload(
        streamUrl: String,
        tmp: File,
        resumeFingerprint: String,
    ): DlResult? {
        val metaFile = ParallelRangeState.metaFileFor(tmp)
        val headReq = Request.Builder()
            .url(streamUrl)
            .head()
            .header("User-Agent", DOWNLOAD_USER_AGENT)
            .build()
        val totalBytes: Long = try {
            httpClient.executeCancellable(headReq) { resp ->
                if (resp.code in TERMINAL_HTTP_STATUS) {
                    lastHttpError = resp.code
                    throw TerminalHttpException(resp.code)
                }
                if (resp.code in RETRYABLE_STATUS) throw IOException("HEAD HTTP ${resp.code}")
                if (!resp.isSuccessful) return@executeCancellable -1L
                val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                if (acceptRanges.contains("bytes", ignoreCase = true) && len >= PARALLEL_MIN_BYTES) len else -1L
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TerminalHttpException) {
            ParallelRangeState.deleteTempAndMeta(tmp)
            return DlResult.FAIL
        } catch (e: IOException) {
            // A rede ou o servidor falhou: isso não diz que o arquivo mudou. O parcial (às vezes dezenas
            // de MB) fica para a próxima tentativa em vez de ser apagado.
            if (metaFile.exists() && tmp.exists()) {
                Timber.tag("FlacDownloadWorker").i("HEAD falhou (%s); parcial preservado", e.message.orEmpty())
                downloadLimiter.report(success = false)
                return DlResult.RETRY
            }
            -1L
        }
        if (totalBytes < PARALLEL_MIN_BYTES) {
            if (metaFile.exists()) ParallelRangeState.deleteTempAndMeta(tmp)
            return null
        }

        // Blocos pequenos numa fila em vez de 4 fatias fixas: quando 3 fatias acabavam, a última
        // terminava sozinha numa conexão (o fim de cada faixa caía para 2-3 MB/s). Agora cada
        // conexão pega o próximo bloco livre e, no fim, só o último bloco (<= 8 MB) fica sozinho.
        val workers = parallelSegmentsFor(totalBytes)
        val segments = parallelChunksFor(totalBytes)
        val resumedState =
            ParallelRangeState.loadValid(
                metaFile = metaFile,
                tmpFile = tmp,
                expectedFingerprint = resumeFingerprint,
                expectedTotalBytes = totalBytes,
                expectedSegmentCount = segments,
            )
        val writtenCounters = java.util.concurrent.atomic.AtomicLongArray(segments)
        val initialDone: Long
        if (resumedState != null) {
            for (idx in 0 until segments) writtenCounters.set(idx, resumedState.written[idx])
            initialDone = resumedState.totalWritten()
            Timber.tag("FlacDownloadWorker").i(
                "Retomando Range paralelo (%d/%d bytes, %d blocos) para '%s'",
                initialDone,
                totalBytes,
                segments,
                currentTitle,
            )
        } else {
            initialDone = 0L
        }

        val checkpointLock = Any()
        val lastCheckpointNs = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
        fun persistCheckpoint() {
            synchronized(checkpointLock) {
                val snapshot = LongArray(segments) { idx -> writtenCounters.get(idx) }
                ParallelRangeState(
                    fingerprint = resumeFingerprint,
                    totalBytes = totalBytes,
                    segmentCount = segments,
                    written = snapshot,
                ).save(metaFile)
            }
        }

        val downloaded = java.util.concurrent.atomic.AtomicLong(initialDone)
        val readThisRun = java.util.concurrent.atomic.AtomicLong(0L)
        return try {
            if (resumedState == null) {
                // Persiste .part.meta ANTES de alocar o arquivo esparso para que um kill abrupto
                // nunca faça o modo linear confundir um arquivo esparso com prefixo contínuo.
                persistCheckpoint()
                java.io.RandomAccessFile(tmp, "rw").use { raf -> raf.setLength(totalBytes) }
            }
            val lastUiNs = java.util.concurrent.atomic.AtomicLong(0L)
            val lastSpeedNs = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
            val lastSpeedBytes = java.util.concurrent.atomic.AtomicLong(initialDone)
            val lastFgNs = java.util.concurrent.atomic.AtomicLong(System.nanoTime())

            val nextChunk = java.util.concurrent.atomic.AtomicInteger(0)
            coroutineScope {
                suspend fun downloadChunk(
                    idx: Int,
                    raf: java.io.RandomAccessFile,
                    buf: ByteArray,
                ) {
                    val rangeStart = ParallelRangeState.segmentStart(idx, totalBytes, segments)
                    if (rangeStart >= totalBytes) return
                    val rangeEnd = ParallelRangeState.segmentEnd(idx, totalBytes, segments)
                    val segmentTotal = ParallelRangeState.segmentTotal(idx, totalBytes, segments)
                    run {
                        var segAttempt = 0
                        var segWritten = writtenCounters.get(idx)
                        while (segWritten < segmentTotal) {
                            currentCoroutineContext().ensureActive()
                            try {
                                val req = Request.Builder()
                                    .url(streamUrl)
                                    .header("User-Agent", DOWNLOAD_USER_AGENT)
                                    .header("Range", "bytes=${rangeStart + segWritten}-$rangeEnd")
                                    .build()
                                httpClient.executeCancellable(req) { resp ->
                                    if (resp.code in TERMINAL_HTTP_STATUS) {
                                        lastHttpError = resp.code
                                        throw TerminalHttpException(resp.code)
                                    }
                                    // Modo paralelo exige 206 + Content-Range exato. Um 200 traria o
                                    // arquivo desde o byte 0 e seria gravado no meio do FLAC (corrupção
                                    // silenciosa): aborta o paralelo e cai no download linear.
                                    if (!RangeSegmentValidator.isValidPartialSegment(
                                            code = resp.code,
                                            contentRange = resp.header("Content-Range"),
                                            expectedStart = rangeStart + segWritten,
                                            expectedEnd = rangeEnd,
                                            expectedTotal = totalBytes,
                                        )
                                    ) {
                                        if (resp.code in RETRYABLE_STATUS) throw IOException("Segment HTTP ${resp.code}")
                                        throw ParallelRangeUnsupported("segment $idx HTTP ${resp.code} range=${resp.header("Content-Range")}")
                                    }
                                    raf.seek(rangeStart + segWritten)
                                    resp.body.byteStream().use { input ->
                                        while (segWritten < segmentTotal) {
                                            currentCoroutineContext().ensureActive()
                                            val maxRead = minOf(buf.size.toLong(), segmentTotal - segWritten).toInt()
                                            val n = input.read(buf, 0, maxRead)
                                            if (n < 0) break
                                            raf.write(buf, 0, n)
                                            segWritten += n
                                            writtenCounters.set(idx, segWritten)
                                            val doneTotal = downloaded.addAndGet(n.toLong())
                                            readThisRun.addAndGet(n.toLong())
                                            val now = System.nanoTime()
                                            val prevCp = lastCheckpointNs.get()
                                            if (now - prevCp >= PARALLEL_CHECKPOINT_INTERVAL_NS &&
                                                lastCheckpointNs.compareAndSet(prevCp, now)
                                            ) {
                                                persistCheckpoint()
                                            }
                                            val prevUi = lastUiNs.get()
                                            if (now - prevUi >= 400_000_000L && lastUiNs.compareAndSet(prevUi, now)) {
                                                val prevSpNs = lastSpeedNs.getAndSet(now)
                                                val prevSpBytes = lastSpeedBytes.getAndSet(doneTotal)
                                                val dt = (now - prevSpNs).coerceAtLeast(1L)
                                                val speed = ((doneTotal - prevSpBytes).coerceAtLeast(0L)) * 1_000_000_000L / dt
                                                setProgress(
                                                    workDataOf(
                                                        "active" to true,
                                                        "done" to doneTotal,
                                                        "total" to totalBytes,
                                                        "speed" to speed,
                                                        "songId" to currentSongId,
                                                        "title" to currentTitle,
                                                        "artist" to currentArtist,
                                                    ),
                                                )
                                                val lastGlobal = lastForegroundNotifyNs.get()
                                                val prevFg = lastFgNs.get()
                                                if (shouldEmitForegroundUpdate(now, prevFg, lastGlobal) &&
                                                    lastForegroundNotifyNs.compareAndSet(lastGlobal, now)
                                                ) {
                                                    lastFgNs.set(now)
                                                    updateProgressNotification(createForegroundInfo(currentTitle, doneTotal, totalBytes, speed))
                                                }
                                            }
                                        }
                                    }
                                    if (segWritten < segmentTotal) throw IOException("Truncated segment $idx")
                                    persistCheckpoint()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: TerminalHttpException) {
                                throw e
                            } catch (e: ParallelRangeUnsupported) {
                                throw e // servidor não respeita Range: sem novas tentativas em paralelo
                            } catch (e: IOException) {
                                persistCheckpoint()
                                if (++segAttempt > 2) throw e
                                backoff(segAttempt)
                            }
                        }
                    }
                }
                val jobs = (0 until minOf(workers, segments)).map {
                    async(FlacDownloadDispatcher) {
                        // Um RandomAccessFile e um buffer reutilizável por worker (em vez de alocar 256 KB por bloco/tentativa).
                        val buf = ByteArray(PARALLEL_READ_BUFFER_BYTES)
                        java.io.RandomAccessFile(tmp, "rw").use { raf ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val idx = nextChunk.getAndIncrement()
                                if (idx >= segments) break
                                downloadChunk(idx, raf, buf)
                            }
                        }
                    }
                }
                jobs.forEach { it.await() }
            }
            val allComplete =
                (0 until segments).all { idx ->
                    writtenCounters.get(idx) >= ParallelRangeState.segmentTotal(idx, totalBytes, segments)
                }
            if (tmp.length() == totalBytes && allComplete) {
                runCatching { metaFile.delete() }
                downloadLimiter.report(success = true)
                DlResult.OK
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
                null
            }
        } catch (e: CancellationException) {
            if (isStopped && downloaded.get() > 0L) {
                persistCheckpoint()
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
            }
            throw e
        } catch (e: TerminalHttpException) {
            lastHttpError = e.code
            ParallelRangeState.deleteTempAndMeta(tmp)
            DlResult.FAIL
        } catch (e: ParallelRangeUnsupported) {
            Timber.tag("FlacDownloadWorker").d("Range paralelo não suportado: %s", e.message)
            ParallelRangeState.deleteTempAndMeta(tmp)
            null
        } catch (e: IOException) {
            if (e.isStorageFull()) throw e
            val savedSoFar = downloaded.get()
            if (resumedState != null && readThisRun.get() < RESUME_MIN_PROGRESS_BYTES) {
                // Retomada sem progresso real: o CDN recusa algum bloco desse arquivo (visto no
                // aparelho: o mesmo bloco falhando em toda tentativa, com URL nova a cada vez, às vezes
                // depois de mandar 1 byte; sem isto a faixa acabava caindo para o YouTube Music). Em vez
                // de repetir para sempre, descarta o parcial e baixa numa conexão só desde o início.
                Timber.tag("FlacDownloadWorker").i(
                    "Range paralelo retomado sem progresso (%s); baixando em conexão única",
                    e.message.orEmpty(),
                )
                ParallelRangeState.deleteTempAndMeta(tmp)
                null
            } else if (savedSoFar > 0L) {
                persistCheckpoint()
                Timber.tag("FlacDownloadWorker").i(
                    "Range paralelo pausado com %d/%d bytes salvos (%s); retomará por segmento",
                    savedSoFar,
                    totalBytes,
                    e.message.orEmpty(),
                )
                DlResult.RETRY
            } else {
                Timber.tag("FlacDownloadWorker").d("Range paralelo abortado sem bytes: %s", e.message)
                ParallelRangeState.deleteTempAndMeta(tmp)
                null
            }
        } catch (e: Exception) {
            // Fallback transparente para download sequencial resiliente (conexão única).
            Timber.tag("FlacDownloadWorker").d("Range paralelo abortado: %s", e.message)
            ParallelRangeState.deleteTempAndMeta(tmp)
            null
        }
    }

    /**
     * Baixa [streamUrl] para [tmp] de forma resiliente com pool de conexões HTTP (OkHttp),
     * usando segmentos paralelos retomáveis por HTTP Range em arquivos >= 2 MB com
     * fallback automático para stream único retomável por Range.
     */
    private suspend fun downloadResilient(
        streamUrl: String,
        tmp: File,
        resumeFingerprint: String,
    ): DlResult {
        val metaFile = ParallelRangeState.metaFileFor(tmp)
        if (!tmp.exists() || tmp.length() == 0L || metaFile.exists()) {
            tryParallelRangeDownload(streamUrl, tmp, resumeFingerprint)?.let { return it }
            // Nunca permite que o modo linear trate um arquivo esparso do modo paralelo como prefixo contínuo.
            if (metaFile.exists()) ParallelRangeState.deleteTempAndMeta(tmp)
        }
        // Um parcial sem origem conhecida, ou de outra fonte/qualidade, não serve de começo para esta URL.
        if (tmp.exists() && LinearResume.resumableTotal(tmp, resumeFingerprint) == null) {
            ParallelRangeState.deleteTempAndMeta(tmp)
        }
        var attempt = 0
        while (true) {
            val existing = if (tmp.exists()) tmp.length() else 0L
            val expectedTotal = if (existing > 0L) LinearResume.resumableTotal(tmp, resumeFingerprint) else null
            if (existing > 0L && expectedTotal == existing) return DlResult.OK // parou entre o último byte e a gravação
            try {
                val request = Request.Builder()
                    .url(streamUrl)
                    .header("User-Agent", DOWNLOAD_USER_AGENT)
                    .apply { if (existing > 0L) header("Range", "bytes=$existing-") }
                    .build()
                var retryAfterHeader: String? = null
                val stepResult: DlResult? = httpClient.executeCancellable(request) { response ->
                    val code = response.code
                    lastHttpError = if (response.isSuccessful) 0 else code
                    if (code in RETRYABLE_STATUS) {
                        retryAfterHeader = response.header("Retry-After")
                        downloadLimiter.report(success = false)
                        // 429/5xx do CDN também segura as próximas consultas à API (circuit breaker).
                        qobuzGate.reportTrouble()
                        if (++attempt > MAX_INTERNAL_RETRIES) return@executeCancellable DlResult.RETRY
                        return@executeCancellable null
                    }
                    val append: Boolean
                    val total: Long
                    when (code) {
                        HttpURLConnection.HTTP_PARTIAL -> {
                            val contentRange = response.header("Content-Range")
                            if (existing > 0L && !RangeSegmentValidator.continuesPartial(contentRange, existing, expectedTotal)) {
                                // Outro arquivo, ou outro trecho do mesmo: juntar os dois estragaria o áudio.
                                Timber.tag("FlacDownloadWorker").w("Retomada recusada (%s, tinha %d bytes)", contentRange, existing)
                                ParallelRangeState.deleteTempAndMeta(tmp)
                                if (++attempt > MAX_INTERNAL_RETRIES) return@executeCancellable DlResult.RETRY
                                return@executeCancellable null
                            }
                            append = true
                            total = parseTotal(contentRange, response.body.contentLength(), existing)
                        }
                        HttpURLConnection.HTTP_OK -> {
                            append = false
                            total = response.body.contentLength()
                            ParallelRangeState.deleteTempAndMeta(tmp) // servidor ignorou o Range: recomeça o arquivo
                        }
                        416 -> { // Range inválido/fora de faixa: descarta o parcial e recomeça limpo
                            ParallelRangeState.deleteTempAndMeta(tmp)
                            if (++attempt > MAX_INTERNAL_RETRIES) return@executeCancellable DlResult.RETRY
                            return@executeCancellable null
                        }
                        else -> return@executeCancellable DlResult.FAIL
                    }
                    if (!append) LinearResume.save(tmp, resumeFingerprint, total)
                    val body = response.body
                    FileOutputStream(tmp, append).use { out ->
                        body.byteStream().use { input -> copyWithProgress(input, out, existing.takeIf { append } ?: 0L, total) }
                    }
                    val got = tmp.length()
                    if (total > 0L && got < total) {
                        // Caiu no meio: retoma de onde parou na próxima volta.
                        if (++attempt > MAX_INTERNAL_RETRIES) return@executeCancellable DlResult.RETRY
                        return@executeCancellable null
                    }
                    downloadLimiter.report(success = true)
                    DlResult.OK
                }
                if (stepResult != null) return stepResult
                backoff(attempt, retryAfterHeader)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (e.isStorageFull()) throw e
                // Mantém o .part para retomar por Range na próxima volta.
                lastHttpError = 0
                if (++attempt > MAX_INTERNAL_RETRIES) return DlResult.RETRY
                backoff(attempt)
            }
        }
    }

    /** Tamanho total do recurso: do cabeçalho Content-Range (resposta 206) ou, na falta, do Content-Length. */
    private fun parseTotal(contentRange: String?, contentLength: Long, existing: Long): Long {
        val fromRange = contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
        if (fromRange != null && fromRange > 0L) return fromRange
        return if (contentLength > 0L) existing + contentLength else -1L
    }

    /** Espera progressiva com pequena variação, respeitando Retry-After quando enviado (ex.: HTTP 429). */
    private suspend fun backoff(attempt: Int, retryAfterHeader: String? = null) {
        val retryAfterMs = parseRetryAfterMs(retryAfterHeader)
        if (retryAfterMs != null) {
            delay(retryAfterMs)
            return
        }
        val base = (400L shl (attempt - 1)).coerceAtMost(8_000L)
        delay(base + (0..250).random())
    }

    /** FLAC: grava tags e capa sem mexer no áudio. Outros contêineres: copia como estão. */
    private fun writeFinal(
        tmp: File,
        out: OutputStream,
        container: String,
        tags: FlacMetadataWriter.Tags,
        cover: ByteArray?,
    ) {
        val bufferedOut = java.io.BufferedOutputStream(out, COPY_BUFFER_BYTES)
        tmp.inputStream().buffered(COPY_BUFFER_BYTES).use { input ->
            when (container) {
                "flac" -> FlacMetadataWriter.rewrite(input, bufferedOut, tags, cover)
                else -> input.copyTo(bufferedOut, COPY_BUFFER_BYTES)
            }
        }
        bufferedOut.flush()
    }

    /** Capa em boa resolução com cache LRU em memória (evita baixar a mesma capa em todas as faixas de um álbum). */
    private suspend fun fetchCover(url: String?): ByteArray? {
        if (url.isNullOrBlank() || !url.startsWith("http")) return null
        val big = url.replace(Regex("=w\\d+-h\\d+[^/]*$"), "=w1200-h1200")
        coverCache.get(big)?.let { return it }
        return try {
            val req = Request.Builder().url(big).build()
            httpClient.executeCancellable(req) { resp ->
                if (!resp.isSuccessful) return@executeCancellable null
                val bytes = resp.body.bytes()
                val valid = bytes.takeIf { it.size in 1..(8 * 1024 * 1024) && FlacMetadataWriter.imageMime(it) != null }
                if (valid != null) coverCache.put(big, valid)
                valid
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun readHeader(open: () -> InputStream?): ByteArray =
        try {
            open()?.use { input ->
                val buf = ByteArray(42)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                buf.copyOf(read)
            } ?: ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
        }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(
                    "download",
                    context.getString(R.string.downloading),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    @SuppressLint("MissingPermission")
    internal suspend fun showDownloadError() {
        createNotificationChannel()
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        // Uma notificação só: se esta era a última faixa de um lote, o resumo consolidado já exibe
        // falhas + botão "Tentar falhas", evitando disparar BATCH_SUMMARY e FAILED_SUMMARY ao mesmo tempo.
        FlacBatchSummaryTracker.recordFailure()
        if (maybeShowBatchSummary()) return
        val failed = countFailed() + 1 // este ainda não consta como FAILED
        val retryIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, FlacRetryReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val summary =
            NotificationCompat.Builder(context, "download")
                .setContentTitle(context.getString(R.string.flac_notif_failed_summary_title))
                .setContentText(context.getString(R.string.flac_notif_failed_summary_text, failed))
                .setSmallIcon(R.drawable.error)
                .setContentIntent(createDownloadsPendingIntent(context, DownloadLibraryTab.PROGRESS))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .addAction(R.drawable.download, context.getString(R.string.flac_notif_retry_failed), retryIntent)
                .build()
        awaitNotificationSlot()
        nm.notify(FAILED_SUMMARY_ID, summary)
    }

    @Volatile
    private var foregroundBlocked: Boolean = false

    @SuppressLint("MissingPermission")
    private suspend fun updateProgressNotification(info: ForegroundInfo) {
        if (!foregroundBlocked) {
            try {
                setForeground(info)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No Android 12+/17 com tela bloqueada, iniciar SystemForegroundService em background
                // lança ForegroundServiceStartNotAllowedException: para de insistir e usa notify() direto.
                foregroundBlocked = true
            }
        }
        runCatching {
            val nm = NotificationManagerCompat.from(context)
            if (nm.areNotificationsEnabled()) nm.notify(FLAC_DOWNLOAD_NOTIFICATION_ID, info.notification)
        }
    }

    private fun createForegroundInfo(
        title: String,
        done: Long = 0L,
        total: Long = -1L,
        bytesPerSec: Long = 0L,
    ): ForegroundInfo {
        val cancel =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, FlacCancelAllReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val builder = NotificationCompat.Builder(context, "download")
            .setContentTitle(context.getString(R.string.downloading))
            .setContentText(title)
            .setSmallIcon(R.drawable.download)
            .setContentIntent(createDownloadsPendingIntent(context, DownloadLibraryTab.PROGRESS))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP_ACTIVE)
            .addAction(R.drawable.close, context.getString(R.string.flac_notif_cancel), cancel)
        if (total > 0L) {
            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
            builder.setProgress(100, pct, false)
            builder.setSubText(
                context.getString(R.string.flac_notif_progress, mb(done), mb(total), mb(bytesPerSec)),
            )
        } else {
            builder.setProgress(0, 0, true)
            if (queuedOthers > 0) builder.setSubText(context.getString(R.string.flac_notif_queue, queuedOthers))
        }
        if (total > 0L && queuedOthers > 0) {
            builder.setContentText("$title — " + context.getString(R.string.flac_notif_queue, queuedOthers))
        }
        val notification = builder.build()

        // ID agregado fixo: todos os workers atualizam a MESMA notificação (antes cada faixa criava a
        // sua e uma playlist estourava o limite de ~5 atualizações/s do NotificationManager).
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                FLAC_DOWNLOAD_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(FLAC_DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    private fun mb(bytes: Long): String = String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / 1_048_576.0)

    companion object {
        const val GROUP_ACTIVE = "zero_flac_active"
        const val FAILED_SUMMARY_ID = 0x5A_F1AC
        /** Notificação foreground única (agregada) de todos os downloads FLAC/MP3 em andamento. */
        const val FLAC_DOWNLOAD_NOTIFICATION_ID = 0x5A_F1AD
        /** Notificação final com resumo agregado do lote (FLAC, MP3, fallback YouTube e tamanho total). */
        const val BATCH_SUMMARY_NOTIFICATION_ID = 0x5A_F1AE
        // Máximo de reagendamentos do worker por falha real antes de desistir (ver [DownloadAttemptLedger]).
        const val MAX_NETWORK_ATTEMPTS = 5

        /** Depois de tantas falhas do servidor de arquivos, uma faixa Hi-Res tenta o FLAC 16-bit. */
        private const val CD_FALLBACK_FROM_FAILURES = 2
        // Máximo de tentativas internas (com retomada por Range) dentro de um único download.
        const val MAX_INTERNAL_RETRIES = 4
        const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        // Status HTTP transitórios que merecem nova tentativa (rede/limite), não falha imediata.
        val RETRYABLE_STATUS = setOf(408, 425, 429, 500, 502, 503, 504)
        // Status HTTP terminais: propagados no modo paralelo para evitar retry inútil no modo linear.
        val TERMINAL_HTTP_STATUS = setOf(401, 403, 404, 410)

        private val ACTIVE_WORK_QUERY: WorkQuery =
            WorkQuery.Builder
                .fromTags(listOf(FlacDownloader.TAG))
                .addStates(listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED))
                .build()

        private val FAILED_WORK_QUERY: WorkQuery =
            WorkQuery.Builder
                .fromTags(listOf(FlacDownloader.TAG))
                .addStates(listOf(WorkInfo.State.FAILED))
                .build()

        private const val PARALLEL_READ_BUFFER_BYTES = 64 * 1024
        private const val LYRICS_AWAIT_GRACE_MS = 2_500L
        private const val POST_FINISH_REFRESH_DEBOUNCE_MS = 1_500L

        private val postFinishScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val postFinishLock = Any()
        private var pendingPostFinishJob: Job? = null
        private val hasSucceededSinceLastScan = java.util.concurrent.atomic.AtomicBoolean(false)

        internal fun schedulePostFinishRefresh(appContext: Context, immediate: Boolean) {
            synchronized(postFinishLock) {
                pendingPostFinishJob?.cancel()
                if (immediate) {
                    pendingPostFinishJob = null
                    LocalAudioIndex.invalidate()
                    runCatching {
                        EntryPointAccessors
                            .fromApplication(appContext, DownloadedTrackCatalogEntryPoint::class.java)
                            .downloadedTrackCatalog()
                            .refresh()
                    }
                    return
                }
                pendingPostFinishJob =
                    postFinishScope.launch {
                        delay(POST_FINISH_REFRESH_DEBOUNCE_MS)
                        LocalAudioIndex.invalidate()
                        runCatching {
                            EntryPointAccessors
                                .fromApplication(appContext, DownloadedTrackCatalogEntryPoint::class.java)
                                .downloadedTrackCatalog()
                                .refresh()
                        }
                    }
            }
        }

        // Pool compartilhado de conexões HTTP/TLS: até 4 segmentos x 4 faixas = 16 conexões (Wi-Fi rápido).
        private const val PARALLEL_MIN_BYTES = 2L * 1024L * 1024L
        private const val PARALLEL_HIRES_MIN_BYTES = 15L * 1024L * 1024L
        private const val COPY_BUFFER_BYTES = 512 * 1024
        private const val PART_RESUME_MAX_AGE_MS = 30L * 60L * 1000L
        private const val PARALLEL_CHECKPOINT_INTERVAL_NS = 1_500_000_000L

        /** Abaixo disso, uma retomada do paralelo conta como "sem progresso". */
        private const val RESUME_MIN_PROGRESS_BYTES = 256L * 1024L

        /** Tamanho de cada bloco da fila do download paralelo. */
        internal const val PARALLEL_CHUNK_BYTES = 8L * 1024L * 1024L

        /** Quantos blocos (unidades da fila e do .part.meta): nunca menos que as conexões. */
        internal fun parallelChunksFor(totalBytes: Long): Int {
            val byChunk = ((totalBytes + PARALLEL_CHUNK_BYTES - 1L) / PARALLEL_CHUNK_BYTES).coerceAtMost(4096L).toInt()
            return maxOf(parallelSegmentsFor(totalBytes), byChunk)
        }

        /**
         * Conexões simultâneas por arquivo: no máximo 2 (Hi-Res grande). Com 4 por faixa e 4 faixas eram
         * até 16 conexões Range no CDN do Qobuz ao mesmo tempo, risco real de bloqueio da conta.
         */
        internal fun parallelSegmentsFor(totalBytes: Long): Int =
            when {
                totalBytes >= PARALLEL_HIRES_MIN_BYTES -> 2
                else -> 1
            }

        internal val httpClient: OkHttpClient by lazy {
            re.muwmix.yuma.innertube.network.SharedHttpClient.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        // Cache LRU de capas em memória (até 4 MB): evita baixar a mesma capa várias vezes numa playlist/álbum.
        // Cada capa é um ByteArray grande (Large Object Space): o cache não precisa guardar mais que um álbum.
        private val coverCache = object : LruCache<String, ByteArray>(4 * 1024 * 1024) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size
        }

        fun clearCoverCache() {
            coverCache.evictAll()
        }

        // Concorrência adaptativa (distribuída entre os 5 nós Monochrome em round-robin): começa em 2
        // faixas simultâneas e recua automaticamente para 1 no primeiro erro/timeout/429/5xx.
        private val downloadLimiter = AdaptiveLimiter(min = 1, max = 2, initial = 2)

        // Uma consulta de API por vez, espaçadas, com circuit breaker (ver [QobuzRequestGate]).
        private val qobuzGate = QobuzRequestGate()

        /** Só um trabalho interrompido por vez confere se a fila acabou (ver [doWork]). */
        private val stoppedCleanUpPending = java.util.concurrent.atomic.AtomicBoolean(false)
        private const val STOPPED_CLEAN_UP_DELAY_MS = 1_000L

        /** URLs assinadas do Qobuz valem ~1 h; acima disso a URL pré-resolvida é descartada. */
        private const val PRE_RESOLVED_MAX_AGE_MS = 40 * 60_000L
        // Pool de disco separado (3 slots) para reescrever tags FLAC sem travar os slots de rede.
        private val diskWriteSemaphore = Semaphore(3)

        @Volatile private var lastQueueCountAtMs: Long = 0L
        @Volatile private var cachedQueueCount: Int = 0
        private const val FOREGROUND_PER_WORKER_INTERVAL_NS = 2_000_000_000L
        // 1 s: com 0,5 s e vários downloads em paralelo o Android descartava notificações
        // ("Package enqueue rate is 5-6/s. Shedding" no log do aparelho).
        private const val FOREGROUND_GLOBAL_INTERVAL_NS = 1_200_000_000L
        private val lastForegroundNotifyNs = java.util.concurrent.atomic.AtomicLong(Long.MIN_VALUE)

        /**
         * Toda notificação de download (início, progresso, erro, resumo) reserva o mesmo intervalo global:
         * espera até [FOREGROUND_GLOBAL_INTERVAL_NS] desde a última de qualquer worker.
         */
        internal suspend fun awaitNotificationSlot() {
            while (true) {
                val now = System.nanoTime()
                val last = lastForegroundNotifyNs.get()
                val waitNs = if (last == Long.MIN_VALUE) 0L else last + FOREGROUND_GLOBAL_INTERVAL_NS - now
                if (waitNs <= 0L) {
                    if (lastForegroundNotifyNs.compareAndSet(last, now)) return
                } else {
                    kotlinx.coroutines.delay((waitNs / 1_000_000L).coerceAtLeast(10L))
                }
            }
        }
    }
}

internal fun shouldEmitForegroundUpdate(
    nowNs: Long,
    lastWorkerAtNs: Long,
    lastGlobalAtNs: Long,
    perWorkerIntervalNs: Long = 2_000_000_000L,
    globalIntervalNs: Long = 1_200_000_000L,
): Boolean {
    val workerElapsed = if (lastWorkerAtNs == Long.MIN_VALUE) perWorkerIntervalNs else nowNs - lastWorkerAtNs
    val globalElapsed = if (lastGlobalAtNs == Long.MIN_VALUE) globalIntervalNs else nowNs - lastGlobalAtNs
    return workerElapsed >= perWorkerIntervalNs && globalElapsed >= globalIntervalNs
}

/** Interpreta o cabeçalho HTTP `Retry-After` (segundos inteiros) limitado a [maxMs] para não travar o worker. */
internal fun parseRetryAfterMs(header: String?, maxMs: Long = 30_000L): Long? {
    val seconds = header?.trim()?.toLongOrNull() ?: return null
    if (seconds <= 0L) return null
    return (seconds * 1_000L).coerceAtMost(maxMs)
}

/**
 * Executa uma chamada OkHttp conectada ao [Job] da coroutine atual: qualquer cancelamento
 * (cancelar fila, perda de Wi-Fi, parada do WorkManager) chama `call.cancel()` imediatamente,
 * abortando o socket sem esperar `readTimeout` (30 s).
 */
internal suspend inline fun <T> OkHttpClient.executeCancellable(
    request: Request,
    crossinline block: suspend (okhttp3.Response) -> T,
): T {
    val call = newCall(request)
    val handle =
        currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }
    return try {
        currentCoroutineContext().ensureActive()
        call.execute().use { response ->
            currentCoroutineContext().ensureActive()
            block(response)
        }
    } catch (e: IOException) {
        if (call.isCanceled() && !currentCoroutineContext().isActive) {
            throw CancellationException("HTTP call cancelled", e)
        }
        throw e
    } finally {
        handle?.dispose()
    }
}
