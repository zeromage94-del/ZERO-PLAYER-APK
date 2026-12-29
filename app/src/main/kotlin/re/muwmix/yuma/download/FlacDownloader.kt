package re.muwmix.yuma.download

import androidx.annotation.StringRes
import androidx.work.WorkInfo
import androidx.core.app.NotificationManagerCompat
import android.content.Context
import android.net.Uri
import android.widget.Toast
import re.muwmix.yuma.R
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.FlacDownloadChargingOnlyKey
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacDownloadWifiOnlyKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.KeepExisting16BitFlacKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import java.time.LocalDateTime

object FlacDownloader {
    /** Tag comum a todos os downloads FLAC: fila, contagem e "Tentar de novo". */
    const val TAG = "flac_download"

    /** Formato pedido explicitamente ao worker (Data key); ausente = FLAC na qualidade das configurações. */
    const val KEY_FORMAT_ID = "formatId"

    /** Tag "song:<id>" em cada pedido: o painel da playlist acompanha cada música pela fila. */
    const val SONG_TAG_PREFIX = "song:"

    /** Tag "queued:<ms>" com a hora do pedido: com [OUT_FINISHED_AT] diz quais faixas formam o lote atual. */
    const val QUEUED_TAG_PREFIX = "queued:"

    /** Saída do worker: bytes gravados, extensão real do arquivo (flac/mp3) e motivo específico de falha. */
    const val OUT_BYTES = "bytes"
    const val OUT_EXT = "ext"
    const val OUT_BITS_PER_SAMPLE = "bitsPerSample"
    const val OUT_FINISHED_AT = "finishedAt"
    const val OUT_FAILURE_REASON = "failureReason"
    const val OUT_FAILURE_DETAIL = "failureDetail"
    const val OUT_HTTP_CODE = "httpCode"
    /** Quando o Qobuz falhou e o download foi encaminhado para outra fonte (ex.: "youtube"). */
    const val OUT_FALLBACK_SOURCE = "fallbackSource"
    const val OUT_FALLBACK_ID = "fallbackId"
    const val FALLBACK_SOURCE_YOUTUBE = "youtube"

    /** Se false, o worker não encaminha falhas do Qobuz para o YouTube (evita loop com fallback inverso). */
    const val KEY_ALLOW_FALLBACK = "allowFallback"

    /** Faixa/disco no álbum (opcionais): viram TRACKNUMBER/DISCNUMBER no FLAC. */
    const val KEY_TRACK_NUMBER = "trackNumber"

    /** ISRC da faixa (Spotify): a linha do banco pode já existir sem ele, e o Qobuz busca primeiro por ISRC. */
    const val KEY_ISRC = "isrc"
    const val KEY_DISC_NUMBER = "discNumber"

    enum class FlacFailureReason(
        @StringRes val messageRes: Int,
        val userMessage: String,
    ) {
        MISSING_INPUT(R.string.qobuz_failed_missing_input, "Incomplete track data"),
        STORAGE_UNAVAILABLE(R.string.qobuz_failed_storage, "Destination folder unavailable or missing permission"),
        SOURCE_UNAVAILABLE(R.string.qobuz_failed_source, "Track not found or lossless source unavailable"),
        NETWORK_ERROR(R.string.qobuz_failed_network, "Network error during download"),
        TIMEOUT(R.string.qobuz_failed_timeout, "Stream download timed out"),
        INVALID_FORMAT(R.string.qobuz_failed_invalid_format, "Server did not return a valid audio file"),
        CORRUPT_FILE(R.string.qobuz_failed_corrupt_file, "Corrupt or incomplete audio file"),
        WRITE_ERROR(R.string.qobuz_failed_write, "Failed to write file to storage"),
        STORAGE_FULL(R.string.qobuz_failed_storage_full, "Not enough free storage on device"),
        UNKNOWN(R.string.qobuz_failed_unknown, "Unexpected download error"),
        ;

        fun localizedMessage(context: Context): String = context.getString(messageRes)
    }

    /**
     * Nome da pasta do álbum. O player nem sempre sabe o álbum na hora de pedir o download
     * (vinha vazio e virava a pasta "untitled"); aí vale o álbum salvo na biblioteca, e só sem
     * nenhum dos dois a faixa vai para "Singles".
     */
    fun folderAlbumName(album: String, libraryAlbum: String?): String =
        album.ifBlank { libraryAlbum.orEmpty() }.ifBlank { "Singles" }

    fun downloadFlac(
        context: Context,
        songId: String,
        title: String,
        artist: String,
        album: String,
        formatId: Int? = null,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        /** Troca o pedido desta música que ainda não terminou. */
        replacePending: Boolean = false,
        /** Permite encaminhar para o YouTube Music se o Qobuz falhar. */
        allowFallback: Boolean = true,
        /** true quando chamado por um lote de playlist/álbum para preservar o destino da coleção. */
        fromBatch: Boolean = false,
        isrc: String? = null,
        /** Espera o Wi-Fi mesmo que as configurações deixem usar os dados móveis. */
        requireWifi: Boolean = false,
    ) {
        if (!fromBatch) {
            DownloadDestinationTracker.recordSingleTrack(
                songId = songId,
                title = title,
                artist = artist,
                album = album,
                formatLabel = if (formatId == 5) "320 kbps" else "FLAC",
            )
        }
        val data =
            Data.Builder()
                .putString("songId", songId)
                .putString("title", title)
                .putString("artist", artist)
                .putString("album", album)
                .putBoolean(KEY_ALLOW_FALLBACK, allowFallback)
                .apply {
                    if (formatId != null) putInt(KEY_FORMAT_ID, formatId)
                    if (trackNumber != null && trackNumber > 0) putInt(KEY_TRACK_NUMBER, trackNumber)
                    if (discNumber != null && discNumber > 0) putInt(KEY_DISC_NUMBER, discNumber)
                    isrc?.trim()?.takeIf(String::isNotEmpty)?.let { putString(KEY_ISRC, it) }
                }
                .build()

        // Preferências do usuário: só no Wi-Fi e/ou só carregando (cache em memória, sem travar a tela)
        val wifiOnly = requireWifi || PreferenceStore.get(FlacDownloadWifiOnlyKey) ?: false
        val chargingOnly = PreferenceStore.get(FlacDownloadChargingOnlyKey) ?: false
        val constraints =
            Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresCharging(chargingOnly)
                .build()

        val queuedAtMs = System.currentTimeMillis()
        FlacQueueState.registerEnqueued(
            FlacQueueTrackSpec(
                songId = songId,
                title = title,
                artist = artist,
                album = album,
                formatId = formatId,
                trackNumber = trackNumber,
                discNumber = discNumber,
                allowFallback = allowFallback,
                isrc = isrc?.trim()?.takeIf(String::isNotEmpty),
                queuedAtMs = queuedAtMs,
            ),
        )
        val request =
            OneTimeWorkRequestBuilder<FlacDownloadWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .addTag(TAG)
                .addTag(SONG_TAG_PREFIX + songId)
                .addTag(QUEUED_TAG_PREFIX + queuedAtMs)
                .build()

        val policy = if (replacePending) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork("flac_download_$songId", policy, request)
    }

    /** Reenfileira, com o mesmo formato, tudo o que falhou (cada falha guarda os dados do pedido). */
    suspend fun retryAllFailed(context: Context) {
        retryFailed(context, songIds = null)
        val nm = NotificationManagerCompat.from(context.applicationContext)
        nm.cancel(FlacDownloadWorker.FAILED_SUMMARY_ID)
        nm.cancel(FlacDownloadWorker.BATCH_SUMMARY_NOTIFICATION_ID)
    }

    /**
     * Reenfileira as falhas de [songIds] (todas, se null) com os dados do pedido original.
     * Devolve as músicas que voltaram para a fila.
     */
    suspend fun retryFailed(context: Context, songIds: Set<String>?): Set<String> {
        val app = context.applicationContext
        FlacQueueState.clearDismissed(songIds)
        val retried = hashSetOf<String>()
        WorkManager.getInstance(app).getWorkInfosByTagFlow(TAG).first()
            .filter { it.state == WorkInfo.State.FAILED }
            .forEach { info ->
                val out = info.outputData
                val songId = out.getString("songId") ?: return@forEach
                val title = out.getString("title") ?: return@forEach
                if (songIds != null && songId !in songIds) return@forEach
                downloadFlac(
                    context = app,
                    songId = songId,
                    title = title,
                    artist = out.getString("artist").orEmpty(),
                    album = out.getString("album").orEmpty(),
                    formatId = out.getInt(KEY_FORMAT_ID, -1).takeIf { it >= 0 },
                    trackNumber = out.getInt(KEY_TRACK_NUMBER, 0).takeIf { it > 0 },
                    discNumber = out.getInt(KEY_DISC_NUMBER, 0).takeIf { it > 0 },
                    allowFallback = out.getBoolean(KEY_ALLOW_FALLBACK, true),
                    fromBatch = true,
                    isrc = out.getString(KEY_ISRC),
                )
                retried += songId
            }
        return retried
    }

    /** Cancela o download de uma única faixa sem apagar arquivos já concluídos. */
    fun cancelTrack(context: Context, songId: String) {
        FlacQueueState.removeTrack(context, songId)
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("flac_download_$songId")
    }

    /** Gerenciador SAF compartilhado (singleton do Hilt). */
    fun safManager(context: Context): SafDirectoryManager =
        EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
            .safDirectoryManager()

    /**
     * Marca a faixa como baixada sem perder a atualização: insere a linha se ainda não existe
     * (IGNORE) e grava `dateDownload` sobre o estado atual do banco, numa transação só.
     */
    suspend fun markDownloaded(database: MusicDatabase, song: SongEntity, tags: FlacMetadataWriter.Tags? = null) {
        database.withTransaction {
            insert(song)
            val current = getSongByIdBlocking(song.id)?.song ?: song
            val updated =
                current.copy(
                    dateDownload = current.dateDownload ?: LocalDateTime.now(),
                    year = current.year ?: tags?.date?.take(4)?.toIntOrNull(),
                    isrc = current.isrc ?: tags?.isrc,
                )
            if (updated != current) update(updated)
        }
    }

    /**
     * Confere rapidamente no disco (pasta padrão ou SAF) se a faixa já existe íntegra em FLAC na qualidade
     * pedida, evitando enfileirar um Worker só para descobrir que o arquivo já estava lá.
     */
    suspend fun hasHealthyLocalFile(
        context: Context,
        title: String,
        artist: String,
        album: String,
        safDirectoryManager: SafDirectoryManager? = null,
        songId: String? = null,
        durationSec: Int? = null,
        acceptLossy320: Boolean = false,
    ): Boolean {
        val appContext = context.applicationContext
        val quality = appContext.dataStore.getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name)
            .toEnum(FlacQuality.HI_RES)
        // Por padrão, um FLAC 16-bit íntegro já conta como baixado na playlist (evita re-download infinito
        // de faixas cuja fonte só existe em 16-bit ou que vieram de servidores comunitários sem bitsPerSample).
        val keepExisting16Bit = appContext.dataStore.getAsync(KeepExisting16BitFlacKey, true)
        val requestedBits = if (acceptLossy320 || quality == FlacQuality.CD || keepExisting16Bit) 16 else 24
        fun adequate(info: LibraryCheck.FlacInfo?): Boolean =
            LibraryCheck.existingIsAdequate(info, requestedBits, 44100) ||
                ExistingDownloadLookup.sourceKnownNoBetter(appContext, songId, info, title, artist)

        // 0) Acabou de ser concluído nesta sessão ou já tem caminho verificado no LocalAudioIndex.
        if (InFlightDownloads.shared.reusable(LibraryCheck.trackIdentity(title, artist), durationSec ?: 0) != null) {
            return true
        }
        val indexed = songId?.takeIf(String::isNotBlank)?.let { re.muwmix.yuma.playback.resolvers.LocalAudioIndex.known(appContext, it) }
        if (indexed != null) {
            if (indexed.codec.equals("flac", ignoreCase = true)) {
                val indexedInfo =
                    LibraryCheck.FlacInfo(
                        sampleRate = indexed.sampleRateHz ?: 44100,
                        bitsPerSample = indexed.bitsPerSample ?: 16,
                        channels = 2,
                        totalSamples = 1L,
                    )
                if (adequate(indexedInfo)) return true
            } else if (acceptLossy320 &&
                indexed.codec.lowercase() in setOf("mp3", "m4a", "ogg") &&
                indexed.sizeBytes >= LibraryCheck.MIN_AUDIO_BYTES
            ) {
                return true
            }
        }

        val saf = safDirectoryManager ?: safManager(appContext)
        val folders = DownloadStorage.readFolders(appContext, saf, artist, folderAlbumName(album, null))
        for (folder in folders) {
            val entries = folder.entries()
            val flac = DownloadStorage.findHealthyFlac(entries, title)
            if (flac != null && adequate(LibraryCheck.parseStreamInfo(flac.second))) return true
            if (acceptLossy320 && DownloadStorage.findHealthyLossy(entries, title) != null) return true
        }
        // Mesma música em outro álbum, em outra raiz ou gravada por uma versão anterior do app.
        val found = ExistingDownloadLookup.findFlac(appContext, title, artist, durationSec, album)
        return found != null && adequate(found.info)
    }

    data class LocalAudioMatch(
        val uri: Uri,
        val codec: String,
        val bitsPerSample: Int?,
        val sampleRateHz: Int?,
        val sizeBytes: Long,
    )

    /**
     * Local-First playback: localiza um arquivo FLAC ou MP3 íntegro já baixado no aparelho
     * (pasta padrão, pasta legada ou SAF) para tocar imediatamente sem rede (funciona offline).
     */
    suspend fun findHealthyLocalAudio(
        context: Context,
        title: String,
        artist: String,
        album: String,
    ): LocalAudioMatch? {
        val appContext = context.applicationContext
        return DownloadStorage
            .readFolders(appContext, safManager(appContext), artist, folderAlbumName(album, null))
            .mapNotNull { bestMatch(it.entries(), title) }
            .maxWithOrNull(AudioQuality)
    }

    /** Cópia melhor que [current] da mesma faixa, na mesma pasta (ex.: 24 bits ao lado da de 16), ou null. */
    fun betterCopyBeside(
        context: Context,
        current: LocalAudioMatch,
    ): LocalAudioMatch? {
        val (name, entries) = DownloadStorage.folderOf(context, current.uri) ?: return null
        return bestMatch(entries, name.substringBeforeLast('.'))?.takeIf { AudioQuality.compare(it, current) > 0 }
    }

    /** FLAC antes de MP3; depois mais bits; depois maior taxa de amostragem. */
    private val AudioQuality =
        compareBy<LocalAudioMatch>({ it.codec == "flac" }, { it.bitsPerSample ?: 0 }, { it.sampleRateHz ?: 0 })

    private fun bestMatch(
        entries: List<AudioEntry>,
        title: String,
    ): LocalAudioMatch? {
        DownloadStorage.findHealthyFlac(entries, title)?.let { (entry, header) ->
            val info = LibraryCheck.parseStreamInfo(header)
            if (info != null) {
                return LocalAudioMatch(entry.uri, "flac", info.bitsPerSample, info.sampleRate, entry.length)
            }
        }
        return DownloadStorage.findHealthyLossy(entries, title)?.let { entry ->
            val ext = entry.name.substringAfterLast('.', "mp3").lowercase()
            LocalAudioMatch(entry.uri, ext, null, 44100, entry.length)
        }
    }

    sealed interface DeleteFlacOutcome {
        data class Deleted(val deletedPath: String?) : DeleteFlacOutcome
        data class PendingSystemDelete(val uris: List<Uri>) : DeleteFlacOutcome
        data object Failed : DeleteFlacOutcome
    }

    internal fun uriExists(context: Context, uri: Uri): Boolean =
        when {
            uri.scheme == "file" -> uri.path?.let { java.io.File(it).exists() } == true
            uri.authority == android.provider.MediaStore.AUTHORITY ->
                runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(android.provider.MediaStore.MediaColumns._ID),
                        null,
                        null,
                        null,
                    )?.use { it.moveToFirst() } == true
                }.getOrDefault(false)
            else ->
                runCatching {
                    androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)?.exists() == true
                }.getOrDefault(false)
        }

    internal fun deleteUriDirectly(context: Context, uri: Uri): Boolean =
        when {
            uri.scheme == "file" ->
                uri.path?.let { path ->
                    val f = java.io.File(path)
                    !f.exists() || f.delete()
                } == true
            uri.authority == android.provider.MediaStore.AUTHORITY ->
                runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            else ->
                runCatching {
                    androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)?.delete() == true
                }.getOrDefault(false)
        }

    suspend fun deleteFlacResult(
        context: Context,
        songId: String,
        title: String,
        artist: String,
        album: String,
        fileUri: Uri? = null,
    ): DeleteFlacOutcome =
        withContext(Dispatchers.IO) {
            runCatching {
                // REPLACE cancela o download em andamento e troca só o registro desta faixa; pruneWork()
                // apagava o de todas (painéis de playlist voltavam a mostrar faixas como pendentes e a
                // lista "Tentar erros novamente" ficava vazia).
                WorkManager
                    .getInstance(context)
                    .enqueueUniqueWork(
                        "flac_download_$songId",
                        androidx.work.ExistingWorkPolicy.REPLACE,
                        androidx.work.OneTimeWorkRequestBuilder<FlacDownloadClearedWorker>().build(),
                    )
            }

            val libraryAlbum = runCatching {
                EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
                    .database().song(songId).first()?.song?.albumName
            }.getOrNull()
            // Pasta atual e a antiga (álbum vazio → "untitled"), para apagar downloads de versões anteriores.
            val albumNames = listOf(folderAlbumName(album, libraryAlbum), album).distinct()
            val saf = safManager(context)
            val safeTitle = sanitizeFileName(title)

            var deletedPath: String? = null
            val seenUris = LinkedHashSet<String>()
            val pendingSystemDeleteUris = ArrayList<Uri>()
            var hasUnrecoverableFailure = false

            fun handleAttempt(uri: Uri, nameFallback: String, deletedNow: Boolean) {
                if (deletedNow || !uriExists(context, uri)) {
                    if (deletedPath == null) deletedPath = uri.path ?: nameFallback
                } else if (uri.authority == android.provider.MediaStore.AUTHORITY) {
                    pendingSystemDeleteUris += uri
                } else {
                    hasUnrecoverableFailure = true
                }
            }

            if (fileUri != null && seenUris.add(fileUri.toString())) {
                val ok = deleteUriDirectly(context, fileUri)
                handleAttempt(fileUri, title, ok)
            }

            for (albumName in albumNames) {
                for (folder in DownloadStorage.readFolders(context, saf, artist, albumName)) {
                    val entries = folder.entries()
                    val names = entries.map { it.name }
                    val matches = buildList {
                        entries.firstOrNull { it.name == "$safeTitle.flac" }?.let(::add)
                        entries.firstOrNull { it.name == "$safeTitle.mp3" }?.let(::add)
                        entries.firstOrNull { it.name == "$safeTitle.m4a" }?.let(::add)
                        entries.firstOrNull { it.name == "$safeTitle.ogg" }?.let(::add)
                        LibraryCheck.findExisting(title, names)
                            ?.let { n -> entries.firstOrNull { it.name == n } }
                            ?.let(::add)
                        entries.filter { LibraryCheck.isLossyAudioOf(title, it.name) }.forEach(::add)
                    }.distinctBy { it.uri.toString() }

                    for (match in matches) {
                        if (!seenUris.add(match.uri.toString())) continue
                        val ok = folder.delete(match)
                        handleAttempt(match.uri, match.name, ok)
                    }
                }
            }

            when {
                pendingSystemDeleteUris.isNotEmpty() ->
                    DeleteFlacOutcome.PendingSystemDelete(pendingSystemDeleteUris.distinct())
                hasUnrecoverableFailure ->
                    DeleteFlacOutcome.Failed
                else ->
                    DeleteFlacOutcome.Deleted(deletedPath)
            }
        }

    private val deleteFallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun deleteFlac(
        context: Context,
        songId: String,
        title: String,
        artist: String,
        album: String,
    ) {
        // Escopo supervisionado do app (não um CoroutineScope solto por clique): a exclusão termina mesmo
        // com o menu fechado e só guarda o Context da aplicação.
        val app = context.applicationContext
        (re.muwmix.yuma.App.applicationScopeOrNull() ?: deleteFallbackScope).launch(Dispatchers.IO) {
            val outcome = deleteFlacResult(app, songId, title, artist, album)
            if (outcome is DeleteFlacOutcome.Deleted) InFlightDownloads.shared.clear()
            if (outcome is DeleteFlacOutcome.Deleted && outcome.deletedPath != null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        app,
                        app.getString(re.muwmix.yuma.R.string.flac_download_deleted, outcome.deletedPath),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }
}
