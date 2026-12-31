package re.muwmix.yuma.download

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.KeepExisting16BitFlacKey
import re.muwmix.yuma.constants.MonochromeSessionExpiresKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.flaccore.community.CommunityLosslessSource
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
import re.muwmix.yuma.ui.utils.orYouTubeCover
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Orquestrador enxuto do download FLAC:
 * - Fase 0 (disco): deduplicação e verificação de alvo gravável ([prepare]);
 * - Fase 1 (rede): resolução Qobuz/Comunidade + transferência HTTP via [FlacRangeDownloader] em paralelo com capa e letra;
 * - Fase 2 (disco): validação, tags, escrita atômica e sidecar via [FlacFinalizer];
 * - Notificações e consultas de fila delegadas a [FlacNotificationPresenter] e [FlacQueueStateInspector].
 */
class FlacDownloadWorker(
    private val context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private sealed interface DownloadOutcome {
        data class Succeeded(
            val data: Data,
            val bytes: Long = 0L,
            val ext: String = "",
        ) : DownloadOutcome

        data class Failed(val data: Data) : DownloadOutcome

        data object Retry : DownloadOutcome
    }

    private sealed interface Preparation {
        data class Done(val outcome: DownloadOutcome) : Preparation

        data class Ready(
            val song: Song,
            val target: AlbumFolder,
            val quality: FlacQuality,
            val entryPoint: FlacDownloaderEntryPoint,
            val lowerQuality: ExistingFlac?,
            val requestedFormatId: Int? = null,
        ) : Preparation
    }

    /** FLAC íntegro já no aparelho, com menos qualidade do que a pedida nas configurações. */
    private data class ExistingFlac(val bytes: Long, val info: LibraryCheck.FlacInfo, val uri: Uri? = null)

    private sealed interface NetworkOutcome {
        data class Done(val outcome: DownloadOutcome) : NetworkOutcome

        data class FallbackToYouTube(
            val song: Song,
            val title: String,
            val artist: String,
            val album: String,
            val reason: FlacDownloader.FlacFailureReason,
            val detail: String?,
            val entryPoint: FlacDownloaderEntryPoint,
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
            val prefetchedCover: ByteArray?,
            val prefetchedLyrics: String? = null,
            val trackInfo: FlacTrackInfo?,
            val entryPoint: FlacDownloaderEntryPoint,
            val supersededFlacUri: Uri? = null,
            val requestedQuality: FlacQuality = FlacQuality.HI_RES,
            val markLosslessUnavailableOnSave: Boolean = false,
        ) : NetworkOutcome
    }

    private class PreResolvedStream(val outcome: QobuzRequestGate.Outcome<StreamUrl>, val resolvedAtMs: Long) {
        val url: StreamUrl? get() = (outcome as? QobuzRequestGate.Outcome.Served)?.value
        val trouble: String? get() = (outcome as? QobuzRequestGate.Outcome.Trouble)?.reason
    }

    private var cdQualityFallback = false
    private var sourceUnanswered = false
    private var lastHttpError: Int = 0
    private var currentTitle: String = ""
    private var currentArtist: String = ""
    private var currentSongId: String = ""
    private var queuedOthers: Int = 0

    @Volatile
    private var foregroundBlocked: Boolean = false

    private val attemptLedger by lazy { DownloadAttemptLedger.of(context) }

    override suspend fun doWork(): Result {
        val trackKey =
            LibraryCheck.trackIdentity(inputData.getString("title").orEmpty(), inputData.getString("artist").orEmpty())
        val outcome =
            try {
                InFlightDownloads.shared.withTrack(trackKey) {
                    doDownload().also {
                        if (it is DownloadOutcome.Succeeded) onTrackFinished(trackKey, it)
                    }
                }
            } finally {
                if (currentCoroutineContext().isActive) {
                    cleanUpIfQueueIsEmpty()
                } else {
                    withContext(NonCancellable) {
                        if (stoppedCleanUpPending.compareAndSet(false, true)) {
                            delay(STOPPED_CLEAN_UP_DELAY_MS)
                            stoppedCleanUpPending.set(false)
                            cleanUpIfQueueIsEmpty()
                        }
                    }
                }
            }

        return when (outcome) {
            is DownloadOutcome.Retry -> Result.retry()
            is DownloadOutcome.Failed -> {
                attemptLedger.clear(id.toString())
                val merged =
                    Data.Builder()
                        .putAll(inputData)
                        .putAll(outcome.data)
                        .putLong(FlacDownloader.OUT_FINISHED_AT, System.currentTimeMillis())
                        .build()
                Result.failure(merged)
            }
            is DownloadOutcome.Succeeded -> {
                attemptLedger.clear(id.toString())
                val merged =
                    Data.Builder()
                        .putAll(outcome.data)
                        .putLong(FlacDownloader.OUT_FINISHED_AT, System.currentTimeMillis())
                        .build()
                Result.success(merged)
            }
        }
    }

    internal suspend fun showDownloadError() {
        FlacNotificationPresenter.showDownloadError(context, id)
    }

    private suspend fun cleanUpIfQueueIsEmpty() {
        if (FlacQueueStateInspector.countQueuedOthersFresh(context, id) != 0) return
        runCatching { NotificationManagerCompat.from(context).cancel(FLAC_DOWNLOAD_NOTIFICATION_ID) }
        if (hasSucceededSinceLastScan.getAndSet(false)) {
            schedulePostFinishRefresh(context.applicationContext, immediate = true)
            runCatching {
                val ep = EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
                ep.localSongScanner().scanIfPermitted(force = false)
            }
        }
    }

    private suspend fun onTrackFinished(trackKey: String?, outcome: DownloadOutcome.Succeeded) {
        val songId = inputData.getString("songId")
        val app = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(app, FlacDownloaderEntryPoint::class.java)
        val duration = songId?.let { id -> entryPoint.database().song(id).first()?.song?.duration } ?: 0
        InFlightDownloads.shared.markFinished(trackKey, outcome.bytes, outcome.ext, duration)
        FlacQueueState.markFinished(songId)
        hasSucceededSinceLastScan.set(true)
        schedulePostFinishRefresh(app, immediate = false)
    }

    private fun failWithReason(
        reason: FlacDownloader.FlacFailureReason,
        title: String = "",
        detail: String? = null,
    ): DownloadOutcome.Failed {
        Timber.tag("FlacDownloadWorker").w(
            "Download falhou [%s] title=%s detail=%s",
            reason.name,
            title.ifBlank { "(unknown)" },
            detail.orEmpty(),
        )
        return DownloadOutcome.Failed(
            workDataOf(
                FlacDownloader.OUT_FAILURE_REASON to reason.name,
                FlacDownloader.OUT_FAILURE_DETAIL to detail.orEmpty().take(300),
                FlacDownloader.OUT_HTTP_CODE to lastHttpError,
            ),
        )
    }

    private suspend fun doDownload(): DownloadOutcome = withContext(FlacDownloadDispatcher) {
        val songId = inputData.getString("songId") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val title = inputData.getString("title") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val artist = inputData.getString("artist") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val album = inputData.getString("album") ?: return@withContext failWithReason(FlacDownloader.FlacFailureReason.MISSING_INPUT)
        val allowFallback = inputData.getBoolean(FlacDownloader.KEY_ALLOW_FALLBACK, true)
        val startedAtMs = SystemClock.elapsedRealtime()

        val prepared =
            when (val prep = prepare(songId, title, artist, album)) {
                is Preparation.Done -> return@withContext prep.outcome
                is Preparation.Ready -> prep
            }

        val netOutcome =
            downloadLimiter.withPermit {
                currentCoroutineContext().ensureActive()
                FlacNotificationPresenter.createNotificationChannel(context)
                queuedOthers = FlacQueueStateInspector.countQueuedOthers(context, id)
                currentTitle = title
                currentArtist = artist
                currentSongId = songId
                publishProgress(done = 0L, total = -1L, speed = 0L)
                coroutineScope {
                    val notifJob =
                        launch {
                            FlacNotificationPresenter.awaitNotificationSlot()
                            updateProgressNotification(title = title)
                        }
                    val resolved = qobuzGate.run { resolveStream(prepared) }
                    val preResolved = PreResolvedStream(resolved, SystemClock.elapsedRealtime())
                    val result = downloadPhaseWithPermit(prepared, title, artist, album, allowFallback, preResolved)
                    notifJob.cancel()
                    result
                }
            }

        return@withContext when (netOutcome) {
            is NetworkOutcome.Done -> netOutcome.outcome
            is NetworkOutcome.FallbackToYouTube -> fallbackToYouTube(netOutcome)
            is NetworkOutcome.ReadyToFinalize -> {
                try {
                    diskWriteSemaphore.withPermit {
                        val finalizer =
                            FlacFinalizer(
                                context = context,
                                canRetryWrite = { canRetryAfterFailure(inTransfer = false) },
                                isStopped = { isStopped },
                                wasCancelledByUser = { wasCancelledByUser() },
                            )
                        val finalizeOutcome =
                            finalizer.finalize(
                                FlacFinalizeRequest(
                                    workId = id,
                                    song = netOutcome.song,
                                    title = netOutcome.title,
                                    artist = netOutcome.artist,
                                    album = netOutcome.album,
                                    baseName = netOutcome.baseName,
                                    tmp = netOutcome.tmp,
                                    target = netOutcome.target,
                                    prefetchedCover = netOutcome.prefetchedCover,
                                    prefetchedLyrics = netOutcome.prefetchedLyrics,
                                    trackInfo = netOutcome.trackInfo,
                                    entryPoint = netOutcome.entryPoint,
                                    supersededFlacUri = netOutcome.supersededFlacUri,
                                    requestedQuality = netOutcome.requestedQuality,
                                    trackNumber = inputData.getInt(FlacDownloader.KEY_TRACK_NUMBER, 0).takeIf { it > 0 },
                                    discNumber = inputData.getInt(FlacDownloader.KEY_DISC_NUMBER, 0).takeIf { it > 0 },
                                    cdQualityFallback = cdQualityFallback,
                                    startedAtMs = startedAtMs,
                                    queuedOthers = queuedOthers,
                                    allowFallback = allowFallback,
                                    markLosslessUnavailableOnSave = netOutcome.markLosslessUnavailableOnSave,
                                ),
                            )
                        when (finalizeOutcome) {
                            is FlacFinalizeOutcome.Saved ->
                                DownloadOutcome.Succeeded(
                                    data =
                                        workDataOf(
                                            FlacDownloader.OUT_BYTES to finalizeOutcome.bytes,
                                            FlacDownloader.OUT_EXT to finalizeOutcome.ext,
                                            FlacDownloader.OUT_BITS_PER_SAMPLE to finalizeOutcome.bitsPerSample,
                                        ),
                                    bytes = finalizeOutcome.bytes,
                                    ext = finalizeOutcome.ext,
                                )
                            is FlacFinalizeOutcome.FallbackToYouTube ->
                                fallbackToYouTube(
                                    NetworkOutcome.FallbackToYouTube(
                                        song = netOutcome.song,
                                        title = netOutcome.title,
                                        artist = netOutcome.artist,
                                        album = netOutcome.album,
                                        reason = finalizeOutcome.reason,
                                        detail = finalizeOutcome.detail,
                                        entryPoint = netOutcome.entryPoint,
                                    ),
                                )
                            is FlacFinalizeOutcome.Failed -> {
                                showDownloadError()
                                failWithReason(finalizeOutcome.reason, netOutcome.title, finalizeOutcome.detail)
                            }
                            FlacFinalizeOutcome.Retry -> DownloadOutcome.Retry
                        }
                    }
                } catch (e: CancellationException) {
                    if (!isStopped || wasCancelledByUser()) {
                        ParallelRangeState.deleteTempAndMeta(netOutcome.tmp)
                    }
                    throw e
                }
            }
        }
    }

    private suspend fun publishProgress(done: Long, total: Long, speed: Long) {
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
    }

    private suspend fun updateProgressNotification(
        title: String,
        done: Long = 0L,
        total: Long = -1L,
        bytesPerSec: Long = 0L,
    ) {
        val info = FlacNotificationPresenter.createForegroundInfo(context, title, queuedOthers, done, total, bytesPerSec)
        FlacNotificationPresenter.notifyFallbackIfForegroundBlocked(
            context = context,
            info = info,
            isBlocked = { foregroundBlocked },
            markBlocked = { foregroundBlocked = true },
            setForegroundFn = { setForeground(it) },
        )
    }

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
                    song = SongEntity(id = songId, title = title, albumName = album, thumbnailUrl = null.orYouTubeCover(songId)),
                    artists = listOf(ArtistEntity(id = artist, name = artist)),
                ),
                persist = storedSong != null,
            )

        InFlightDownloads.shared
            .reusable(LibraryCheck.trackIdentity(title, artist), song.song.duration)
            ?.let { done ->
                FlacDownloader.markDownloaded(entryPoint.database(), song.song, null)
                return Preparation.Done(
                    DownloadOutcome.Succeeded(
                        data = workDataOf(FlacDownloader.OUT_BYTES to done.bytes, FlacDownloader.OUT_EXT to done.ext),
                        bytes = done.bytes,
                        ext = done.ext,
                    ),
                )
            }

        val folderAlbum = FlacDownloader.folderAlbumName(album, song.song.albumName)
        val requestedFormatId = inputData.getInt(FlacDownloader.KEY_FORMAT_ID, -1).takeIf { it > 0 }
        val wants320 = requestedFormatId == CommunityLosslessSource.MP3_320_QUALITY
        val quality =
            requestedFormatId?.let { fid -> FlacQuality.entries.firstOrNull { it.streamQuality == fid } }
                ?: context.dataStore.getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name).toEnum(FlacQuality.HI_RES)
        val keepExisting16Bit = context.dataStore.getAsync(KeepExisting16BitFlacKey, true)
        val requestedBits = if (wants320 || quality == FlacQuality.CD || keepExisting16Bit) 16 else 24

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
                (indexedInfo != null && (
                    LibraryCheck.existingIsAdequate(indexedInfo, requestedBits, 44100) ||
                        ExistingDownloadLookup.sourceKnownNoBetter(context, songId, indexedInfo, title, artist)
                    )) ||
                    (wants320 &&
                        indexed.codec.lowercase() in setOf("mp3", "m4a") &&
                        indexed.sizeBytes >= LibraryCheck.MIN_AUDIO_BYTES)
            if (adequate) {
                FlacDownloader.markDownloaded(entryPoint.database(), song.song, null)
                val codec = indexed.codec.lowercase()
                return Preparation.Done(
                    DownloadOutcome.Succeeded(
                        data = workDataOf(FlacDownloader.OUT_BYTES to indexed.sizeBytes, FlacDownloader.OUT_EXT to codec),
                        bytes = indexed.sizeBytes,
                        ext = codec,
                    ),
                )
            }
        }

        val target =
            when (val t = DownloadStorage.writeTarget(context, saf, artist, folderAlbum)) {
                is DownloadStorage.Target.Ready -> t.folder
                is DownloadStorage.Target.Unavailable -> {
                    showDownloadError()
                    return Preparation.Done(failWithReason(FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE, title, t.detail))
                }
            }

        val folders = (listOf(target) + DownloadStorage.readFolders(context, saf, artist, folderAlbum)).distinctBy { it.folderKey() }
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
                    return Preparation.Done(
                        DownloadOutcome.Succeeded(
                            data = workDataOf(FlacDownloader.OUT_BYTES to flac.first.length, FlacDownloader.OUT_EXT to "flac"),
                            bytes = flac.first.length,
                            ext = "flac",
                        ),
                    )
                }
                if (lowerQuality == null && info != null) lowerQuality = ExistingFlac(flac.first.length, info, flac.first.uri)
            }
            if (wants320) {
                val lossy = DownloadStorage.findHealthyLossy(entries, title)
                if (lossy != null) {
                    val ext = lossy.name.substringAfterLast('.', "mp3").lowercase()
                    registerDownloaded(entryPoint, song, title, artist, album)
                    return Preparation.Done(
                        DownloadOutcome.Succeeded(
                            data = workDataOf(FlacDownloader.OUT_BYTES to lossy.length, FlacDownloader.OUT_EXT to ext),
                            bytes = lossy.length,
                            ext = ext,
                        ),
                    )
                }
            }
        }

        if (lowerQuality == null) {
            ExistingDownloadLookup
                .findFlac(context, title, artist, song.song.duration.takeIf { it > 0 }, folderAlbum)
                ?.let { found ->
                    if (LibraryCheck.existingIsAdequate(found.info, requestedBits, 44100) ||
                        ExistingDownloadLookup.sourceKnownNoBetter(context, songId, found.info, title, artist)
                    ) {
                        FlacDownloader.markDownloaded(entryPoint.database(), song.song, null)
                        return Preparation.Done(
                            DownloadOutcome.Succeeded(
                                data = workDataOf(FlacDownloader.OUT_BYTES to found.bytes, FlacDownloader.OUT_EXT to "flac"),
                                bytes = found.bytes,
                                ext = "flac",
                            ),
                        )
                    }
                    lowerQuality = ExistingFlac(found.bytes, found.info, found.uri)
                }
        }
        return Preparation.Ready(song, target, quality, entryPoint, lowerQuality, requestedFormatId)
    }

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

    private suspend fun resolveStream(prepared: Preparation.Ready): StreamUrl? {
        sourceUnanswered = false
        return try {
            requestStream(prepared)
        } catch (e: LosslessLookupException) {
            if (e.kind == LosslessLookupException.Kind.DISABLED) {
                Timber.tag("FlacDownloadWorker").w("Nenhuma fonte lossless ativa para '%s': %s", prepared.song.song.title, e.message)
                sourceUnanswered = true
                return null
            }
            // Tanto RETRY_LATER quanto UNANSWERED (falha/sessão/rate-limit temporário em Qobuz ou Comunidade)
            // devem reagendar a busca lossless antes de cair para YouTube Music (sempre última opção).
            Timber.tag("FlacDownloadWorker").w("Fonte lossless instável para '%s' (%s): %s", prepared.song.song.title, e.kind, e.message)
            throw e
        }
    }

    private suspend fun requestStream(prepared: Preparation.Ready): StreamUrl? {
        val resolver = prepared.entryPoint.losslessStreamResolver()
        val transferFailures = attemptLedger.failuresOf(id.toString()).transfer
        if (prepared.requestedFormatId == null &&
            prepared.quality != FlacQuality.CD &&
            transferFailures >= CD_FALLBACK_FROM_FAILURES
        ) {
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
        val explicitFormatId = prepared.requestedFormatId
        return if (explicitFormatId != null) {
            resolver.resolveFormatForDownload(prepared.song, explicitFormatId)
        } else {
            resolver.resolveForDownload(prepared.song, prepared.quality)
        }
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

        val fresh =
            if (SystemClock.elapsedRealtime() - preResolved.resolvedAtMs <= PRE_RESOLVED_MAX_AGE_MS) {
                preResolved
            } else {
                PreResolvedStream(qobuzGate.run { resolveStream(prepared) }, SystemClock.elapsedRealtime())
            }
        var streamUrl = fresh.url
        val trouble = fresh.trouble
        var highQuality320Fallback = false
        if (streamUrl == null && trouble != null && canRetryAfterFailure(inTransfer = false)) {
            Timber.tag("FlacDownloadWorker").w("Fonte de FLAC com problema para '%s' (%s): reagendando", title, trouble)
            downloadLimiter.report(success = false)
            return NetworkOutcome.Done(DownloadOutcome.Retry)
        }
        if (streamUrl == null && trouble != null) {
            return failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, trouble).also {
                if (it is NetworkOutcome.Done) showDownloadError()
            }
        }
        // Antes de recorrer ao YouTube Music, tenta 320 kbps / AAC High (Qobuz formato 5 / Monochrome q=high / Custom)
        // quando nenhuma fonte lossless teve a faixa em FLAC e não há FLAC 16-bit já salvo no aparelho.
        if (streamUrl == null && !sourceUnanswered && allowFallback &&
            prepared.requestedFormatId == null && prepared.lowerQuality == null
        ) {
            val hqOutcome =
                qobuzGate.run {
                    runCatching {
                        prepared.entryPoint.losslessStreamResolver()
                            .resolveFormatForDownload(prepared.song, CommunityLosslessSource.MP3_320_QUALITY)
                    }.getOrNull()
                }
            val hqUrl = (hqOutcome as? QobuzRequestGate.Outcome.Served)?.value
            if (hqUrl != null) {
                Timber.tag("FlacDownloadWorker").i(
                    "Sem FLAC para '%s': usando fallback 320 kbps/AAC High (%s, %s) antes do YouTube",
                    title,
                    hqUrl.codec,
                    hqUrl.origin,
                )
                streamUrl = hqUrl
                highQuality320Fallback = true
            }
        }
        if (streamUrl == null) {
            val detail = if (sourceUnanswered) "no lossless source answered" else "not found in any lossless source"
            val markNotInLosslessCatalog = !sourceUnanswered && prepared.requestedFormatId == null
            return failOrFallback(FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE, detail, notInCatalog = markNotInLosslessCatalog).also {
                if (it is NetworkOutcome.Done) showDownloadError()
            }
        }

        val existing = prepared.lowerQuality
        val sourceReportedNoBetter =
            existing != null && (
                LibraryCheck.sourceIsNoBetter(existing.info, streamUrl.bitsPerSample, streamUrl.sampleRateHz) ||
                    (streamUrl.bitsPerSample == null && existing.info.bitsPerSample >= 16)
            )
        if (existing != null && sourceReportedNoBetter) {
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
                DownloadOutcome.Succeeded(
                    data = workDataOf(FlacDownloader.OUT_BYTES to existing.bytes, FlacDownloader.OUT_EXT to "flac"),
                    bytes = existing.bytes,
                    ext = "flac",
                ),
            )
        }

        val tmpDir =
            (prepared.target as? AlbumFolder.FileFolder)?.dir
                ?: File(context.externalCacheDir ?: context.cacheDir, "flac_download").apply { mkdirs() }
        // Nome determinístico por songId (e não pelo UUID do WorkRequest) para que Pausar/Retomar
        // reaproveite o mesmo .part/.part.meta sem recomeçar do zero nem vazar arquivos órfãos.
        val tmp = File(tmpDir, partFileNameFor(song.song.id))
        if (cdQualityFallback) ParallelRangeState.deleteTempAndMeta(tmp)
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
        val coverCandidates = listOfNotNull(streamUrl.coverArtUrl, song.song.thumbnailUrl).distinct()
        val primaryArtist = song.artists.map { it.name }.firstOrNull { it.isNotBlank() } ?: artist
        val lastWorkerFgNs = AtomicLong(System.nanoTime())
        val rangeDownloader =
            FlacRangeDownloader(
                httpClient = httpClient,
                dispatcher = FlacDownloadDispatcher,
                onLimiterReport = { ok -> downloadLimiter.report(success = ok) },
                onGateTrouble = { qobuzGate.reportTrouble() },
                onProgress = { done, total, speed ->
                    publishProgress(done, total, speed)
                    val now = System.nanoTime()
                    if (FlacNotificationPresenter.tryAcquireForegroundSlot(now, lastWorkerFgNs.get())) {
                        lastWorkerFgNs.set(now)
                        updateProgressNotification(title = currentTitle, done = done, total = total, bytesPerSec = speed)
                    }
                },
                isStopped = { isStopped },
            )

        return try {
            val (transfer, prefetchedCover, prefetchedLyrics) =
                coroutineScope {
                    val coverDeferred = async(FlacDownloadDispatcher) { rangeDownloader.fetchCoverFromCandidates(coverCandidates, coverCache) }
                    val lyricsDeferred =
                        async(FlacDownloadDispatcher) {
                            FlacLyricsSidecar.fetchLyrics(
                                database = entryPoint.database(),
                                songId = song.song.id,
                                title = song.song.title.ifBlank { title },
                                artist = primaryArtist,
                                durationSeconds = song.song.duration,
                            )
                        }
                    val res =
                        rangeDownloader.downloadResilient(
                            streamUrl = streamUrl.url,
                            tmp = tmp,
                            resumeFingerprint = resumeFingerprint,
                            titleForLog = title,
                            knownContentLength = streamUrl.contentLengthBytes,
                        )
                    val cover =
                        if (res.outcome == FlacRangeDownloader.Outcome.OK) {
                            try {
                                coverDeferred.await()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }
                        } else {
                            coverDeferred.cancel()
                            null
                        }
                    val lyrics =
                        if (res.outcome == FlacRangeDownloader.Outcome.OK) {
                            try {
                                withTimeoutOrNull(LYRICS_AWAIT_GRACE_MS) { lyricsDeferred.await() }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }.also {
                                if (lyricsDeferred.isActive) lyricsDeferred.cancel()
                            }
                        } else {
                            lyricsDeferred.cancel()
                            null
                        }
                    Triple(res, cover, lyrics)
                }

            lastHttpError = transfer.lastHttpError
            if (transfer.outcome == FlacRangeDownloader.Outcome.OK &&
                streamUrl.codec.equals("flac", ignoreCase = true) &&
                !cdQualityFallback &&
                prepared.quality != FlacQuality.CD
            ) {
                ExistingDownloadLookup.rememberSourceQuality(
                    context,
                    song.song.id,
                    streamUrl.bitsPerSample,
                    streamUrl.sampleRateHz,
                    title = title,
                    artist = artist,
                )
            }

            when (transfer.outcome) {
                FlacRangeDownloader.Outcome.OK ->
                    NetworkOutcome.ReadyToFinalize(
                        song = song,
                        title = title,
                        artist = artist,
                        album = album,
                        baseName = baseName,
                        tmp = tmp,
                        target = prepared.target,
                        prefetchedCover = prefetchedCover,
                        prefetchedLyrics = prefetchedLyrics,
                        trackInfo = streamUrl.trackInfo,
                        entryPoint = entryPoint,
                        supersededFlacUri = prepared.lowerQuality?.uri,
                        requestedQuality = prepared.quality,
                        markLosslessUnavailableOnSave = highQuality320Fallback,
                    )
                FlacRangeDownloader.Outcome.RETRY -> {
                    if (canRetryAfterFailure(inTransfer = true)) {
                        NetworkOutcome.Done(DownloadOutcome.Retry)
                    } else {
                        ParallelRangeState.deleteTempAndMeta(tmp)
                        failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, "max retries reached").also {
                            if (it is NetworkOutcome.Done) showDownloadError()
                        }
                    }
                }
                FlacRangeDownloader.Outcome.FAIL -> {
                    ParallelRangeState.deleteTempAndMeta(tmp)
                    if (lastHttpError == 401 && streamUrl.origin.startsWith("community:monochrome")) {
                        runCatching {
                            context.dataStore.edit { prefs ->
                                prefs.remove(MonochromeSessionTokenKey)
                                prefs.remove(MonochromeSessionExpiresKey)
                            }
                        }
                    }
                    // O link da fonte comunitária vale por pouco tempo e para poucos pedidos: recusado, pede-se outro.
                    val refusedLink = lastHttpError == 401 || lastHttpError == 403
                    if (refusedLink && streamUrl.origin.startsWith("community:monochrome")) {
                        runCatching { entryPoint.communityStreamResolver().invalidateMonochromeGrant() }
                    }
                    if (refusedLink && streamUrl.origin.startsWith("community:") && canRetryAfterFailure(inTransfer = true)) {
                        Timber.tag("FlacDownloadWorker").w("Link recusado (HTTP %d) para '%s': pedindo outro", lastHttpError, title)
                        return NetworkOutcome.Done(DownloadOutcome.Retry)
                    }
                    failOrFallback(
                        FlacDownloader.FlacFailureReason.NETWORK_ERROR,
                        "http failure (code=$lastHttpError, origin=${streamUrl.origin})",
                    ).also {
                        if (it is NetworkOutcome.Done) showDownloadError()
                    }
                }
            }
        } catch (e: SocketTimeoutException) {
            if (canRetryAfterFailure(inTransfer = true)) {
                NetworkOutcome.Done(DownloadOutcome.Retry)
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
                NetworkOutcome.Done(DownloadOutcome.Retry)
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
                failOrFallback(FlacDownloader.FlacFailureReason.NETWORK_ERROR, e.message).also {
                    if (it is NetworkOutcome.Done) showDownloadError()
                }
            }
        } catch (e: CancellationException) {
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

    private fun canRetryAfterFailure(inTransfer: Boolean): Boolean =
        attemptLedger.record(id.toString(), inTransfer).total <= MAX_NETWORK_ATTEMPTS

    private suspend fun wasCancelledByUser(): Boolean =
        FlacQueueStateInspector.wasCancelledByUser(context, id, inputData.getString("songId"))

    private suspend fun fallbackToYouTube(outcome: NetworkOutcome.FallbackToYouTube): DownloadOutcome {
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
            FlacNotificationPresenter.maybeShowBatchSummary(context, id)
            DownloadOutcome.Succeeded(
                data =
                    workDataOf(
                        FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE,
                        FlacDownloader.OUT_FALLBACK_ID to youtubeId,
                        FlacDownloader.OUT_EXT to "youtube",
                    ),
                bytes = 0L,
                ext = "youtube",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("FlacDownloadWorker").w(e, "Fallback YouTube Music falhou ao enfileirar '%s'", outcome.title)
            showDownloadError()
            failWithReason(outcome.reason, outcome.title, outcome.detail)
        }
    }

    companion object {
        const val GROUP_ACTIVE = FlacNotificationPresenter.GROUP_ACTIVE
        const val FAILED_SUMMARY_ID = FlacNotificationPresenter.FAILED_SUMMARY_ID
        const val FLAC_DOWNLOAD_NOTIFICATION_ID = FlacNotificationPresenter.FLAC_DOWNLOAD_NOTIFICATION_ID
        const val BATCH_SUMMARY_NOTIFICATION_ID = FlacNotificationPresenter.BATCH_SUMMARY_NOTIFICATION_ID
        const val MAX_NETWORK_ATTEMPTS = 5
        private const val CD_FALLBACK_FROM_FAILURES = 2
        const val MAX_INTERNAL_RETRIES = FlacRangeDownloader.MAX_INTERNAL_RETRIES
        const val DOWNLOAD_USER_AGENT = FlacRangeDownloader.DOWNLOAD_USER_AGENT
        val RETRYABLE_STATUS = FlacRangeDownloader.RETRYABLE_STATUS
        val TERMINAL_HTTP_STATUS = FlacRangeDownloader.TERMINAL_HTTP_STATUS
        internal const val PARALLEL_CHUNK_BYTES = FlacRangeDownloader.PARALLEL_CHUNK_BYTES

        private const val LYRICS_AWAIT_GRACE_MS = 600L
        private const val POST_FINISH_REFRESH_DEBOUNCE_MS = 1_500L
        private const val PART_RESUME_MAX_AGE_MS = 30L * 60L * 1000L
        private const val STOPPED_CLEAN_UP_DELAY_MS = 1_000L
        private const val PRE_RESOLVED_MAX_AGE_MS = 40 * 60_000L

        private val postFinishScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val postFinishLock = Any()
        private var pendingPostFinishJob: Job? = null
        private val hasSucceededSinceLastScan = AtomicBoolean(false)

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

        internal fun parallelChunksFor(totalBytes: Long): Int = FlacRangeDownloader.parallelChunksFor(totalBytes)

        internal fun parallelSegmentsFor(totalBytes: Long): Int = FlacRangeDownloader.parallelSegmentsFor(totalBytes)

        internal fun partFileNameFor(songId: String): String {
            val clean = songId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val hash = songId.hashCode().toUInt().toString(16)
            return if (clean.isNotEmpty() && clean == songId && clean.length <= 64) {
                ".$clean.part"
            } else {
                ".${clean.take(48).ifBlank { "track" }}_$hash.part"
            }
        }

        internal val httpClient: OkHttpClient by lazy {
            re.muwmix.yuma.innertube.network.SharedHttpClient.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        private val coverCache =
            object : LruCache<String, ByteArray>(4 * 1024 * 1024) {
                override fun sizeOf(key: String, value: ByteArray): Int = value.size
            }

        fun clearCoverCache() {
            coverCache.evictAll()
        }

        private val downloadLimiter = AdaptiveLimiter(min = 2, max = 4, initial = 3, growAfter = 6)
        private val qobuzGate = QobuzRequestGate()
        private val stoppedCleanUpPending = AtomicBoolean(false)
        private val diskWriteSemaphore = Semaphore(3)

        internal suspend fun awaitNotificationSlot() = FlacNotificationPresenter.awaitNotificationSlot()
    }
}
