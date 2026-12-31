/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import re.muwmix.yuma.playback.ExoDownloadService

import re.muwmix.yuma.playback.MusicService

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.SQLException
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadProgress
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.AudioQualityKey
import re.muwmix.yuma.constants.FlacDownloadChargingOnlyKey
import re.muwmix.yuma.constants.FlacDownloadWifiOnlyKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.di.DownloadCache
import re.muwmix.yuma.di.PlayerCache
import re.muwmix.yuma.R
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.flaccore.qbdlx.QbdlxQobuzSource
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.playback.engine.ChunkedDataSource
import re.muwmix.yuma.playback.engine.STREAM_CHUNK_BYTES
import re.muwmix.yuma.playback.engine.UnreadableDownloads
import re.muwmix.yuma.playback.resolvers.formatIdForSource
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.AuthScopedCacheValue
import re.muwmix.yuma.utils.ProxyAuth
import re.muwmix.yuma.utils.StreamClientUtils
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import re.muwmix.yuma.utils.isLowDataModeActive
import re.muwmix.yuma.utils.retryWithoutPlaybackLoginContext
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadFailureReason {
    MATCH_FAILED,
    TIMED_OUT,
    LOGIN_REQUIRED,
    ACCESS_DENIED,
    RATE_LIMITED,
    NO_CONNECTION,
    STORAGE_UNAVAILABLE,
    STREAM_FAILED,
}

@Immutable
data class DownloadBatchSummary(
    val completed: Int,
    val failed: Int,
    val timestampMs: Long,
    val matchFailed: Int = 0,
    val hiRes24Bit: Int = 0,
    val cd16Bit: Int = 0,
    val youtubeFallback: Int = 0,
)

/** Percorre o índice e fecha o cursor sempre, inclusive quando a leitura falha no meio. */
internal inline fun DownloadIndex.forEachDownload(action: (Download) -> Unit) =
    getDownloads().use { cursor ->
        while (cursor.moveToNext()) action(cursor.download)
    }

@Singleton
class DownloadUtil
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        val database: MusicDatabase,
        val databaseProvider: DatabaseProvider,
        @DownloadCache val downloadCache: Cache,
        @PlayerCache val playerCache: Cache,
        private val qbdlxSource: dagger.Lazy<QbdlxQobuzSource>,
        private val communitySource: dagger.Lazy<re.muwmix.yuma.flaccore.community.CommunityLosslessSource>,
    ) {
        private val connectivityManager = context.getSystemService<ConnectivityManager>()!!
        private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val songUrlCache = DownloadStreamUrls()
        private val pacer = DownloadPacer()
        private val downloadExecutor =
            Executors.newFixedThreadPool(DEFAULT_MAX_PARALLEL_DOWNLOADS, backgroundThreadFactory("youtube-download"))
        private val downloadPreloadLock = Any()

        /** Uma entrada por faixa adiantada, até ela sair da fila: quem já tentou não tenta de novo a cada mudança. */
        private val downloadPreloads = HashMap<String, Job>()

        private val mediaOkHttpClient: OkHttpClient by lazy {
            re.muwmix.yuma.innertube.network.SharedHttpClient
                .newBuilder()
                .proxySelector(
                    object : java.net.ProxySelector() {
                        override fun select(uri: java.net.URI?): List<java.net.Proxy> = listOf(YouTube.streamOkHttpProxy)

                        override fun connectFailed(
                            uri: java.net.URI?,
                            sa: java.net.SocketAddress?,
                            ioe: java.io.IOException?,
                        ) = Unit
                    },
                )
                .proxyAuthenticator(ProxyAuth.proxyAuthenticator)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val request = chain.request()
                    val host = request.url.host
                    val isYouTubeMediaHost =
                        host.endsWith("googlevideo.com") ||
                            host.endsWith("googleusercontent.com") ||
                            host.endsWith("youtube.com") ||
                            host.endsWith("youtube-nocookie.com") ||
                            host.endsWith("ytimg.com")

                    if (!isYouTubeMediaHost) return@addInterceptor chain.proceed(request)

                    val requestProfile = StreamClientUtils.resolveRequestProfile(request.url)
                    chain.proceed(
                        StreamClientUtils
                            .applyRequestProfile(
                                request.newBuilder(),
                                requestProfile,
                            ).build(),
                    )
                }.build()
        }

        private val _downloads = MutableStateFlow<Map<String, Download>>(emptyMap())

        /** Só muda quando um download muda de estado; o percentual sai em [downloadProgress]. */
        val downloads: StateFlow<Map<String, Download>> = _downloads.asStateFlow()
        val completedDownloadIds = MutableStateFlow<Set<String>>(emptySet())

        /** Bitmask de [Requirements] não atendidos (ex.: NETWORK_UNMETERED / DEVICE_CHARGING) quando a fila está aguardando. */
        private val _notMetRequirements = MutableStateFlow(0)
        val notMetRequirements: StateFlow<Int> = _notMetRequirements.asStateFlow()

        /** IDs que falharam no YouTube Music e estão com fallback assíncrono para Qobuz em andamento. */
        private val pendingQobuzFallbacks: MutableSet<String> = ConcurrentHashMap.newKeySet()

        // Removidos enquanto o índice ainda era lido: a leitura inicial não pode trazê-los de volta.
        private val removedBeforeMerge: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile private var indexMerged = false

        /** Termina com [indexMerged] quando a leitura inicial do índice acaba, inclusive se ela falhar. */
        private val indexRead = CompletableDeferred<Boolean>()
        private val _failureReasons = MutableStateFlow<Map<String, DownloadFailureReason>>(emptyMap())
        val failureReasons: StateFlow<Map<String, DownloadFailureReason>> = _failureReasons.asStateFlow()

        /** O índice do Media3 guarda que falhou, mas não o porquê: sem isto o motivo sumia ao reabrir o app. */
        private val failureReasonPrefs by lazy { context.getSharedPreferences("download_failure_reasons", Context.MODE_PRIVATE) }
        private val lastResolveFailures = ConcurrentHashMap<String, DownloadFailureReason>()
        private val _batchSummary = MutableStateFlow<DownloadBatchSummary?>(null)
        val batchSummary: StateFlow<DownloadBatchSummary?> = _batchSummary.asStateFlow()
        private val batchLock = Any()
        private val batchCompletedIds = mutableSetOf<String>()
        private val batchFailedIds = mutableSetOf<String>()
        private val batchMatchFailedIds = mutableSetOf<String>()

        // O DownloadManager só avisa mudanças de estado. Estes são os Download vivos (o Media3 atualiza os bytes
        // deles durante o download): dá para ler o progresso daqui sem passar pela main thread.
        private val runningDownloads = MutableStateFlow<Map<String, Download>>(emptyMap())
        private val runningSnapshots = MutableStateFlow<Map<String, Download>>(emptyMap())
        private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())

        /** Percentual (0 a 100) das músicas baixando agora. Só para telas que mostram progresso. */
        val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

        /** [downloads] com os bytes e o percentual atuais. Só para telas que mostram progresso. */
        val downloadsWithProgress: Flow<Map<String, Download>> =
            combine(downloads, runningSnapshots, ::withLiveProgress).distinctUntilChanged()

        // Playlists entram na fila uma faixa por vez: a fila fica vazia por instantes entre elas.
        // O resumo do lote só fecha depois que a fila fica parada de verdade.
        private var batchSummaryJob: Job? = null

        private suspend fun pollProgress(running: Map<String, Download>) {
            while (true) {
                val current = running.mapValues { it.value.toProgressSnapshot() }
                if (isVisibleProgress(runningSnapshots.value, current)) {
                    runningSnapshots.value = current
                    _downloadProgress.value =
                        current.mapValues { it.value.percentDownloaded }.filterValues { it >= 0f }
                }
                if (running.isEmpty()) return
                delay(PROGRESS_POLL_INTERVAL_MS)
            }
        }

        /** O lote foi cancelado: o resumo dele não aparece mais, nem depois que a fila parar. */
        fun discardBatchSummary() {
            synchronized(batchLock) {
                batchCompletedIds.clear()
                batchFailedIds.clear()
                batchMatchFailedIds.clear()
            }
            _batchSummary.value = null
            NotificationManagerCompat.from(context).cancel(BATCH_SUMMARY_NOTIFICATION_ID)
        }

        fun dismissBatchSummary() {
            _batchSummary.value = null
        }

        private suspend fun resolveDownloadAudioQuality(lowDataModeActive: Boolean): AudioQuality =
            if (lowDataModeActive) {
                AudioQuality.LOW
            } else {
                context.dataStore.getAsync(AudioQualityKey, AudioQuality.AUTO.name).toEnum(AudioQuality.AUTO)
            }

        private suspend fun resolveDownloadDataSpec(dataSpec: DataSpec): DataSpec {
            val mediaId = dataSpec.key ?: error("No media id")
            val youtubeId =
                if (SpotifyPlaceholders.isPlaceholder(mediaId)) {
                    SpotifyPlaceholders.resolve(mediaId, database, force = false)?.id
                        ?: run {
                            lastResolveFailures[mediaId] = DownloadFailureReason.MATCH_FAILED
                            throw IOException("Unable to match Spotify track: $mediaId")
                        }
                } else {
                    mediaId
                }
            val length = if (dataSpec.length >= 0) dataSpec.length else 1
            if (playerCache.isCached(mediaId, dataSpec.position, length) &&
                playerCacheContinuesDownload(downloadCache, playerCache, mediaId)
            ) {
                lastResolveFailures.remove(mediaId)
                return dataSpec
            }
            // A faixa começou com a resolução adiantada ainda em curso: espera por ela em vez de pedir de novo.
            synchronized(downloadPreloadLock) { downloadPreloads[mediaId] }?.join()
            val lowDataModeActive = context.isLowDataModeActive()
            val requestedAudioQuality = resolveDownloadAudioQuality(lowDataModeActive)
            val streamCacheKey = buildSongUrlCacheKey(youtubeId, requestedAudioQuality)
            val authFingerprint = YouTube.currentPlaybackAuthState().fingerprint
            songUrlCache[streamCacheKey]
                ?.takeIf {
                    it.isValidFor(
                        authFingerprint = authFingerprint,
                        minimumRemainingMs = YTPlayerUtils.STREAM_URL_EXPIRY_SAFETY_MS,
                    )
                }?.let {
                    prepareDownloadFormat(downloadCache, playerCache, mediaId, it.url)
                    lastResolveFailures.remove(mediaId)
                    return dataSpec.withUri(it.url.toUri())
                }
            val playbackData = fetchDownloadStreamWithRetry(mediaId, youtubeId, requestedAudioQuality, lowDataModeActive)
            persistPlaybackMetadata(mediaId, playbackData)

            val streamUrl = playbackData.streamUrl

            songUrlCache[streamCacheKey] =
                AuthScopedCacheValue(
                    url = streamUrl,
                    expiresAtMs = System.currentTimeMillis() + (playbackData.streamExpiresInSeconds * 1000L),
                    authFingerprint = playbackData.authFingerprint,
                )
            prepareDownloadFormat(downloadCache, playerCache, mediaId, streamUrl, playbackData.format.itag)
            lastResolveFailures.remove(mediaId)
            return dataSpec.withUri(streamUrl.toUri())
        }

        /**
         * Falha passageira (rede, timeout) ao resolver o stream ganha mais tentativas com espera crescente.
         * Bloqueio do YouTube (429/403) não é repetido aqui: o [pacer] já pausa o lote inteiro.
         */
        private suspend fun fetchDownloadStreamWithRetry(
            mediaId: String,
            youtubeId: String,
            audioQuality: AudioQuality,
            lowDataModeActive: Boolean,
        ): YTPlayerUtils.PlaybackData {
            for (attempt in 1..RESOLVE_MAX_ATTEMPTS) {
                val result = fetchDownloadStream(mediaId, youtubeId, audioQuality, lowDataModeActive)
                result.getOrNull()?.let { return it }
                val error = result.exceptionOrNull() ?: error("Unreachable")
                if (error is CancellationException) throw error
                if (attempt == RESOLVE_MAX_ATTEMPTS || isThrottled(error)) throw error
                Timber.tag(TAG).w(error, "Stream resolve failed for %s (attempt %d/%d), retrying", mediaId, attempt, RESOLVE_MAX_ATTEMPTS)
                delay(RESOLVE_RETRY_BASE_DELAY_MS * attempt)
            }
            error("Unreachable")
        }

        private suspend fun fetchDownloadStream(
            mediaId: String,
            youtubeId: String,
            audioQuality: AudioQuality,
            lowDataModeActive: Boolean,
        ): Result<YTPlayerUtils.PlaybackData> {
            delay(pacer.reserveSlot(SystemClock.elapsedRealtime()))
            return withContext(Dispatchers.IO) {
                context.retryWithoutPlaybackLoginContext {
                    YTPlayerUtils.playerResponseForDownload(
                        youtubeId,
                        audioQuality = audioQuality,
                        connectivityManager = connectivityManager,
                        networkMetered = lowDataModeActive,
                        pinnedFormat = partialDownloadFormat(downloadCache, mediaId),
                    )
                }
            }.onSuccess { pacer.onSuccess(SystemClock.elapsedRealtime()) }
                .onFailure { if (isThrottled(it)) pacer.onThrottled(SystemClock.elapsedRealtime()) }
        }

        private fun onStreamRejected(
            mediaId: String,
            url: String,
            httpStatusCode: Int,
        ) {
            songUrlCache.onRejected(SpotifyPlaceholders.streamIdFor(mediaId), url, httpStatusCode)
            when (httpStatusCode) {
                HTTP_TOO_MANY_REQUESTS -> pacer.onThrottled(SystemClock.elapsedRealtime())
                HTTP_FORBIDDEN -> pacer.onRejected(SystemClock.elapsedRealtime())
            }
        }

        /** Segura a thread do download durante a pausa do lote; cancelar o download interrompe a espera. */
        private fun awaitBatchPause() {
            val now = SystemClock.elapsedRealtime()
            check(!pacer.isBlocked(now)) { "YouTube is still blocking downloads after several pauses" }
            val pauseMs = pacer.pauseRemainingMs(now)
            if (pauseMs <= 0L) return
            Timber.tag(TAG).w("YouTube is blocking requests: downloads paused for %d s", pauseMs / 1000)
            Thread.sleep(pauseMs)
        }

        private val dataSourceFactory =
            ResolvingDataSource.Factory(
                CacheDataSource
                    .Factory()
                    .setCache(playerCache)
                    .setUpstreamDataSourceFactory(
                        ChunkedDataSource.Factory(
                            upstream =
                                RejectionReportingDataSource.Factory(
                                    OkHttpDataSource.Factory(mediaOkHttpClient),
                                    ::onStreamRejected,
                                ),
                            chunkBytes = STREAM_CHUNK_BYTES,
                        ),
                    ).setCacheWriteDataSinkFactory(
                        CacheDataSink.Factory().setCache(playerCache).setBufferSize(DOWNLOAD_WRITE_BUFFER_SIZE),
                    ),
            ) { dataSpec ->
                try {
                    awaitBatchPause()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Interrupted while downloads were paused", e)
                }
                val future = CompletableFuture<DataSpec>()
                val resolveJob =
                    downloadScope.launch(Dispatchers.IO) {
                        try {
                            future.complete(resolveDownloadDataSpec(dataSpec))
                        } catch (e: Throwable) {
                            future.completeExceptionally(e)
                        }
                    }
                try {
                    future.get(DOWNLOAD_RESOLVE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    resolveJob.cancel()
                    dataSpec.key?.let { lastResolveFailures[it] = DownloadFailureReason.TIMED_OUT }
                    throw IOException("Timed out resolving download stream for ${dataSpec.key}", e)
                } catch (e: ExecutionException) {
                    val cause = e.cause ?: e
                    dataSpec.key?.let { key ->
                        lastResolveFailures.putIfAbsent(key, classifyException(cause))
                    }
                    Timber.tag(TAG).w("Could not resolve download %s: %s", dataSpec.key, describeDownloadFailure(cause))
                    throw asDownloadException(cause)
                } catch (e: InterruptedException) {
                    resolveJob.cancel()
                    Thread.currentThread().interrupt()
                    throw IOException("Interrupted resolving download stream", e)
                }
            }

        val downloadNotificationHelper =
            DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)

        val downloadManager: DownloadManager =
            DownloadManager(
                context,
                databaseProvider,
                downloadCache,
                dataSourceFactory,
                downloadExecutor,
            ).apply {
                maxParallelDownloads = DEFAULT_MAX_PARALLEL_DOWNLOADS
                minRetryCount = DEFAULT_MIN_RETRY_COUNT
                addListener(
                    object : DownloadManager.Listener {
                        override fun onInitialized(downloadManager: DownloadManager) {
                            updateWaitingRequirements(downloadManager)
                            updateNextDownloadPreload(downloadManager)
                        }

                        override fun onWaitingForRequirementsChanged(
                            downloadManager: DownloadManager,
                            waitingForRequirements: Boolean,
                        ) {
                            updateWaitingRequirements(downloadManager)
                        }

                        override fun onRequirementsStateChanged(
                            downloadManager: DownloadManager,
                            requirements: Requirements,
                            notMetRequirements: Int,
                        ) {
                            updateWaitingRequirements(downloadManager)
                        }

                        private fun updateWaitingRequirements(downloadManager: DownloadManager) {
                            _notMetRequirements.value =
                                if (downloadManager.isWaitingForRequirements) {
                                    downloadManager.notMetRequirements
                                } else {
                                    0
                                }
                        }

                        override fun onDownloadChanged(
                            downloadManager: DownloadManager,
                            download: Download,
                            finalException: Exception?,
                        ) {
                            val downloadId = download.request.id
                            val snapshot = download.toProgressSnapshot()
                            _downloads.update { map -> map + (downloadId to snapshot) }
                            runningDownloads.update { map ->
                                if (download.state == Download.STATE_DOWNLOADING) map + (downloadId to download) else map - downloadId
                            }
                            if (download.state == Download.STATE_QUEUED ||
                                download.state == Download.STATE_DOWNLOADING ||
                                download.state == Download.STATE_RESTARTING
                            ) {
                                batchSummaryJob?.cancel()
                            }
                            if (download.state == Download.STATE_COMPLETED) {
                                completedDownloadIds.update { it + downloadId }
                                markDownloaded(downloadId)
                                UnreadableDownloads.remove(downloadId)
                                clearFailureReason(downloadId)
                                lastResolveFailures.remove(downloadId)
                                DownloadFallbackGuard.clear(downloadId, context)
                                synchronized(batchLock) {
                                    batchFailedIds.remove(downloadId)
                                    batchMatchFailedIds.remove(downloadId)
                                    batchCompletedIds.add(downloadId)
                                }
                            } else if (download.state == Download.STATE_FAILED) {
                                val reason = classifyDownloadFailure(finalException, downloadId)
                                Timber.tag(TAG).e(
                                    finalException,
                                    "Download failed: id=%s, reason=%s, cause=%s, failureReason=%d, bytesDownloaded=%d",
                                    downloadId,
                                    reason,
                                    describeDownloadFailure(finalException),
                                    download.failureReason,
                                    download.bytesDownloaded,
                                )
                                invalidateCachedStreamUrls(SpotifyPlaceholders.streamIdFor(downloadId))
                                completedDownloadIds.update { it - downloadId }
                                _failureReasons.update { it + (downloadId to reason) }
                                failureReasonPrefs.edit { putString(downloadId, reason.name) }
                                val cameFromQobuz = DownloadFallbackGuard.consumeFallbackFromQobuz(downloadId, context)
                                val attemptQobuzFallback =
                                    !cameFromQobuz &&
                                        DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(
                                            reason = reason,
                                            allowFallback = true,
                                            qobuzEnabled = true,
                                        )
                                if (attemptQobuzFallback) {
                                    // Evita contabilizar como falha definitiva no resumo de lote enquanto
                                    // o fallback para Qobuz ainda está decidindo/enfileirando.
                                    pendingQobuzFallbacks.add(downloadId)
                                    batchSummaryJob?.cancel()
                                    downloadScope.launch {
                                        val handedOff =
                                            try {
                                                tryFallbackToQobuz(downloadId, reason)
                                            } finally {
                                                pendingQobuzFallbacks.remove(downloadId)
                                            }
                                        if (!handedOff) {
                                            recordBatchFailure(downloadId, reason)
                                        }
                                        if (pendingQobuzFallbacks.isEmpty()) {
                                            withContext(Dispatchers.Main) {
                                                if (downloadManager.isIdle) {
                                                    scheduleBatchSummary(downloadManager)
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    recordBatchFailure(downloadId, reason)
                                }
                            } else {
                                if (download.state == Download.STATE_STOPPED) {
                                    completedDownloadIds.update { it - downloadId }
                                }
                                clearFailureReason(downloadId)
                            }
                            updateWaitingRequirements(downloadManager)
                            updateNextDownloadPreload(downloadManager)
                        }

                        override fun onIdle(downloadManager: DownloadManager) {
                            updateWaitingRequirements(downloadManager)
                            scheduleBatchSummary(downloadManager)
                        }

                        private fun recordBatchFailure(
                            downloadId: String,
                            reason: DownloadFailureReason,
                        ) {
                            synchronized(batchLock) {
                                batchCompletedIds.remove(downloadId)
                                batchFailedIds.add(downloadId)
                                if (reason == DownloadFailureReason.MATCH_FAILED) {
                                    batchMatchFailedIds.add(downloadId)
                                } else {
                                    batchMatchFailedIds.remove(downloadId)
                                }
                            }
                        }

                        private fun scheduleBatchSummary(downloadManager: DownloadManager) {
                            batchSummaryJob?.cancel()
                            if (pendingQobuzFallbacks.isNotEmpty()) return
                            batchSummaryJob =
                                downloadScope.launch(Dispatchers.Main) {
                                    delay(BATCH_SETTLE_MS)
                                    if (downloadManager.isIdle && pendingQobuzFallbacks.isEmpty()) {
                                        publishBatchSummary()
                                    }
                                }
                        }

                        private fun publishBatchSummary() {
                            if (pendingQobuzFallbacks.isNotEmpty()) return
                            val summary =
                                synchronized(batchLock) {
                                    val completed = batchCompletedIds.size
                                    val failed = batchFailedIds.size
                                    val matchFailed = batchMatchFailedIds.size
                                    batchCompletedIds.clear()
                                    batchFailedIds.clear()
                                    batchMatchFailedIds.clear()
                                    if (completed + failed > 0) {
                                        DownloadBatchSummary(
                                            completed = completed,
                                            failed = failed,
                                            timestampMs = System.currentTimeMillis(),
                                            matchFailed = matchFailed,
                                        )
                                    } else {
                                        null
                                    }
                                } ?: return
                            _batchSummary.value = summary
                            postBatchSummaryNotification(summary)
                        }

                        override fun onDownloadRemoved(
                            downloadManager: DownloadManager,
                            download: Download,
                        ) {
                            val downloadId = download.request.id
                            if (!indexMerged) removedBeforeMerge.add(downloadId)
                            _downloads.update { map -> map - downloadId }
                            runningDownloads.update { map -> map - downloadId }
                            completedDownloadIds.update { it - downloadId }
                            UnreadableDownloads.remove(downloadId)
                            clearFailureReason(downloadId)
                            lastResolveFailures.remove(downloadId)
                            DownloadFallbackGuard.clear(downloadId, context)
                            DownloadFallbackGuard.clearBadge(downloadId, context)
                            updateNextDownloadPreload(downloadManager)
                        }
                    },
                )
            }

        init {
            downloadScope.launch { DownloadFallbackGuard.warmUp(context) }
            downloadScope.launch {
                val result = mutableMapOf<String, Download>()
                try {
                    downloadManager.downloadIndex.forEachDownload {
                        val download = it.toProgressSnapshot()
                        result[download.request.id] = download
                    }
                } catch (e: IOException) {
                    Timber.tag(TAG).e(e, "Could not read the download index")
                    return@launch
                } catch (e: SQLException) {
                    Timber.tag(TAG).e(e, "Could not read the download index")
                    return@launch
                }
                _failureReasons.update { savedFailureReasons(failureReasonPrefs.all) + it }
                // O listener já emite eventos enquanto o índice é lido: o que ele publicou é mais novo.
                _downloads.update { current -> mergeIndexSnapshot(result, current, removedBeforeMerge) }
                completedDownloadIds.update { current ->
                    val live = _downloads.value
                    current + result.keys.filter { live[it]?.state == Download.STATE_COMPLETED }
                }
                indexMerged = true
                removedBeforeMerge.clear()
                withContext(Dispatchers.Main) {
                    updateNextDownloadPreload(downloadManager)
                }
            }.invokeOnCompletion { indexRead.complete(indexMerged) }
            // Cada download que começa ou termina reinicia a leitura; sem nenhum baixando, ela para.
            downloadScope.launch(Dispatchers.Default) { runningDownloads.collectLatest(::pollProgress) }
            downloadScope.launch {
                var previousFingerprint: String? = null
                YouTube.authStateFlow
                    .map { it.fingerprint }
                    .distinctUntilChanged()
                    .collect { fingerprint ->
                        if (previousFingerprint != null && previousFingerprint != fingerprint) {
                            songUrlCache.clear()
                        }
                        previousFingerprint = fingerprint
                    }
            }
            // Paridade de "Apenas Wi-Fi" e "Apenas carregando" no DownloadManager do ExoPlayer (YouTube Music).
            downloadScope.launch {
                context.dataStore.data
                    .map { prefs ->
                        (prefs[FlacDownloadWifiOnlyKey] ?: false) to (prefs[FlacDownloadChargingOnlyKey] ?: false)
                    }.distinctUntilChanged()
                    .collect { (wifiOnly, chargingOnly) ->
                        val requirements = buildDownloadRequirements(wifiOnly = wifiOnly, chargingOnly = chargingOnly)
                        withContext(Dispatchers.Main) {
                            downloadManager.requirements = requirements
                            _notMetRequirements.value =
                                if (downloadManager.isWaitingForRequirements) {
                                    downloadManager.notMetRequirements
                                } else {
                                    0
                                }
                        }
                    }
            }
        }

        /**
         * [completedDownloadIds] depois de lido o índice do disco: antes disso o conjunto está vazio ou pela
         * metade. null quando o índice não pôde ser lido, e aí não dá para dizer que um download sumiu.
         */
        suspend fun completedIdsOnceLoaded(): Set<String>? = if (indexRead.await()) completedDownloadIds.value else null

        fun getDownload(songId: String): Flow<Download?> = downloads.map { it[songId] }.distinctUntilChanged()

        /**
         * Solta a fila que ficou parada. O [DownloadManager] nasce pausado e quem o solta é o serviço de download,
         * que o Android não religa depois de "Forçar parada": sem isto a fila só andava quando a pessoa pedia outra
         * música. Chamar com o app aberto, na thread principal.
         */
        fun resumeWaitingDownloads() {
            if (!downloadManager.isInitialized) {
                downloadManager.addListener(
                    object : DownloadManager.Listener {
                        override fun onInitialized(downloadManager: DownloadManager) {
                            downloadManager.removeListener(this)
                            resumeWaitingDownloads()
                        }
                    },
                )
                return
            }
            if (!downloadManager.downloadsPaused || downloadManager.currentDownloads.none { it.state == Download.STATE_QUEUED }) return
            runCatching { DownloadService.start(context, ExoDownloadService::class.java) }
                .onFailure { Timber.tag(TAG).w(it, "Could not resume the waiting downloads") }
        }

        private fun Download.toProgressSnapshot(): Download {
            val progressSnapshot =
                DownloadProgress().apply {
                    bytesDownloaded = this@toProgressSnapshot.bytesDownloaded
                    percentDownloaded = this@toProgressSnapshot.percentDownloaded
                }
            return Download(
                request,
                state,
                startTimeMs,
                updateTimeMs,
                contentLength,
                stopReason,
                failureReason,
                progressSnapshot,
            )
        }

        private fun buildSongUrlCacheKey(
            mediaId: String,
            requestedAudioQuality: AudioQuality,
        ): String = "$mediaId:${requestedAudioQuality.name}"

        private fun invalidateCachedStreamUrls(mediaId: String) {
            for (quality in AudioQuality.entries) {
                songUrlCache.remove(buildSongUrlCacheKey(mediaId, quality))
            }
        }

        private fun persistPlaybackMetadata(
            mediaId: String,
            playbackData: YTPlayerUtils.PlaybackData,
        ) {
            downloadScope.launch {
                runCatching {
                    val format = playbackData.format
                    val contentLength = format.contentLength ?: 0L
                    val resolvedCodecs =
                        format.mimeType
                            .substringAfter("codecs=", "")
                            .removeSurrounding("\"")
                            .substringBefore("\"")

                    database.query {
                        upsert(
                            FormatEntity(
                                id = formatIdForSource(mediaId, PlaybackSource.YT_MUSIC),
                                itag = format.itag,
                                mimeType = format.mimeType.split(";")[0],
                                codecs = resolvedCodecs,
                                bitrate = format.displayBitrate,
                                sampleRate = format.audioSampleRate,
                                contentLength = contentLength,
                                loudnessDb = playbackData.audioConfig?.loudnessDb,
                                perceptualLoudnessDb = playbackData.audioConfig?.perceptualLoudnessDb,
                                playbackUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
                            ),
                        )

                        // A data de download não entra aqui: o áudio ainda nem começou a chegar (ver [markDownloaded]).
                        if (getSongByIdBlocking(mediaId) == null) {
                            upsert(
                                SongEntity(
                                    id = mediaId,
                                    title = playbackData.videoDetails?.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.unknown),
                                    duration = playbackData.videoDetails?.lengthSeconds?.toIntOrNull() ?: 0,
                                    thumbnailUrl =
                                        playbackData.videoDetails
                                            ?.thumbnail
                                            ?.thumbnails
                                            ?.lastOrNull()
                                            ?.url,
                                ),
                            )
                        }

                        val thumbnailUrl =
                            getSongByIdBlocking(mediaId)?.song?.thumbnailUrl
                                ?: playbackData.videoDetails?.thumbnail?.thumbnails?.lastOrNull()?.url
                        if (!thumbnailUrl.isNullOrBlank()) {
                            SingletonImageLoader.get(context).enqueue(
                                ImageRequest.Builder(context)
                                    .data(thumbnailUrl)
                                    .diskCachePolicy(CachePolicy.ENABLED)
                                    .memoryCachePolicy(CachePolicy.DISABLED)
                                    .build(),
                            )
                        }
                    }
                }
            }
        }

        /**
         * Grava a data de download quando o arquivo termina de chegar. Antes ela era gravada ao descobrir
         * a URL, até para a próxima da fila: uma faixa que falhou ou foi cancelada ficava marcada como
         * baixada, e o botão "Baixar tudo" mostrava a playlist inteira como concluída.
         */
        private fun markDownloaded(mediaId: String) {
            downloadScope.launch {
                runCatching {
                    database.withTransaction {
                        val song = getSongByIdBlocking(mediaId)?.song
                        if (song != null && song.dateDownload == null) update(song.copy(dateDownload = LocalDateTime.now()))
                    }
                }.onFailure { Timber.tag(TAG).w(it, "Could not save the download date of %s", mediaId) }
            }
        }

        private fun updateNextDownloadPreload(downloadManager: DownloadManager) {
            val states = downloadManager.currentDownloads.map { it.request.id to it.state }
            val targets = nextPreloadIds(states, DEFAULT_MAX_PARALLEL_DOWNLOADS, PRELOAD_LOOKAHEAD)
            val waiting = states.mapTo(HashSet()) { it.first }
            val started = ArrayList<Job>()
            val abandoned = ArrayList<Job>()
            synchronized(downloadPreloadLock) {
                downloadPreloads.entries.removeAll { (id, job) -> (id !in waiting).also { gone -> if (gone) abandoned += job } }
                for (id in targets) {
                    if (id in downloadPreloads) continue
                    val job =
                        downloadScope.launch(start = CoroutineStart.LAZY) {
                            try {
                                preloadStreamUrl(id)
                            } catch (exception: CancellationException) {
                                throw exception
                            } catch (_: Exception) {
                                // O próprio download tenta de novo e mostra o erro.
                            }
                        }
                    downloadPreloads[id] = job
                    started += job
                }
            }
            abandoned.forEach { it.cancel() }
            started.forEach { it.start() }
        }

        private fun postBatchSummaryNotification(summary: DownloadBatchSummary) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val (title, baseText, iconRes) =
                when {
                    summary.failed == 0 ->
                        Triple(
                            context.getString(R.string.download_complete),
                            context.resources.getQuantityString(R.plurals.n_song, summary.completed, summary.completed),
                            R.drawable.download,
                        )

                    summary.completed == 0 ->
                        Triple(
                            context.getString(R.string.download_failed_state),
                            context.resources.getQuantityString(R.plurals.n_song, summary.failed, summary.failed),
                            R.drawable.error,
                        )

                    else ->
                        Triple(
                            context.getString(R.string.downloads),
                            "${context.getString(R.string.download_complete)}: ${summary.completed} · ${
                                context.getString(R.string.download_failed_state)
                            }: ${summary.failed}",
                            R.drawable.download,
                        )
                }
            val text =
                if (summary.matchFailed > 0) {
                    "$baseText · ${context.getString(R.string.download_batch_match_failed_suffix, summary.matchFailed)}"
                } else {
                    baseText
                }
            val targetTab = if (summary.failed > 0) DownloadLibraryTab.PROGRESS else DownloadLibraryTab.DOWNLOADED
            val notification =
                NotificationCompat
                    .Builder(context, ExoDownloadService.CHANNEL_ID)
                    .setSmallIcon(iconRes)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(createDownloadsPendingIntent(context, targetTab))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .build()
            try {
                NotificationManagerCompat.from(context).notify(BATCH_SUMMARY_NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
                // Missing POST_NOTIFICATIONS permission
            }
        }

        private suspend fun preloadStreamUrl(mediaId: String) {
            val now = SystemClock.elapsedRealtime()
            if (pacer.isBlocked(now) || pacer.pauseRemainingMs(now) > 0L) return
            if (playerCache.isCached(mediaId, 0, 1)) return
            val youtubeId =
                if (SpotifyPlaceholders.isPlaceholder(mediaId)) {
                    SpotifyPlaceholders.resolve(mediaId, database, force = false)?.id ?: return
                } else {
                    mediaId
                }
            val lowDataModeActive = context.isLowDataModeActive()
            val requestedAudioQuality = resolveDownloadAudioQuality(lowDataModeActive)
            val streamCacheKey = buildSongUrlCacheKey(youtubeId, requestedAudioQuality)
            val authFingerprint = YouTube.currentPlaybackAuthState().fingerprint
            if (songUrlCache[streamCacheKey]?.isValidFor(authFingerprint, YTPlayerUtils.STREAM_URL_EXPIRY_SAFETY_MS) == true) {
                return
            }
            val playbackData =
                fetchDownloadStream(mediaId, youtubeId, requestedAudioQuality, lowDataModeActive).getOrNull() ?: return
            persistPlaybackMetadata(mediaId, playbackData)
            songUrlCache[streamCacheKey] =
                AuthScopedCacheValue(
                    url = playbackData.streamUrl,
                    expiresAtMs = System.currentTimeMillis() + (playbackData.streamExpiresInSeconds * 1000L),
                    authFingerprint = playbackData.authFingerprint,
                )
        }

        private fun clearFailureReason(mediaId: String) {
            _failureReasons.update { map ->
                if (mediaId in map) map - mediaId else map
            }
            if (failureReasonPrefs.contains(mediaId)) failureReasonPrefs.edit { remove(mediaId) }
        }

        /**
         * Quando o download pelo YouTube Music falha por restrição/stream (ex.: LOGIN_REQUIRED) e o
         * Qobuz está ativo, encaminha automaticamente a faixa para baixar em FLAC pelo Qobuz, com
         * [FlacDownloader.downloadFlac] (`allowFallback = false`) para nunca criar loop.
         */
        private suspend fun tryFallbackToQobuz(
            downloadId: String,
            reason: DownloadFailureReason,
        ): Boolean {
            return try {
                val enabled = qbdlxSource.get().isEnabledForStreaming() || communitySource.get().isEnabled()
                if (!DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(reason, allowFallback = true, qobuzEnabled = enabled)) {
                    return false
                }
                val dbSong = database.getSongByIdBlocking(downloadId)
                val placeholderMeta = if (dbSong == null) SpotifyPlaceholders.metadataFor(downloadId) else null
                val title = dbSong?.song?.title?.takeIf { it.isNotBlank() } ?: placeholderMeta?.title?.takeIf { it.isNotBlank() } ?: return false
                val artist =
                    dbSong?.artists?.mapNotNull { it.name.takeIf(String::isNotBlank) }?.joinToString(", ")?.takeIf { it.isNotBlank() }
                        ?: placeholderMeta?.artists?.mapNotNull { it.name.takeIf(String::isNotBlank) }?.joinToString(", ")?.takeIf { it.isNotBlank() }
                        ?: return false
                val album = dbSong?.song?.albumName.orEmpty().ifBlank { placeholderMeta?.album?.title.orEmpty() }
                val isrc = dbSong?.song?.isrc?.takeIf(String::isNotBlank)

                Timber.tag(TAG).w(
                    "Fallback YouTube Music -> FLAC para '%s' (id=%s, motivo=%s)",
                    title,
                    downloadId,
                    reason,
                )
                FlacDownloader.downloadFlac(
                    context = context,
                    songId = downloadId,
                    title = title,
                    artist = artist,
                    album = album,
                    allowFallback = false,
                    isrc = isrc,
                )
                synchronized(batchLock) {
                    batchFailedIds.remove(downloadId)
                    batchMatchFailedIds.remove(downloadId)
                }
                clearFailureReason(downloadId)
                DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, downloadId, false)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Fallback YouTube Music -> Qobuz falhou para %s", downloadId)
                false
            }
        }

        private fun classifyDownloadFailure(
            finalException: Throwable?,
            mediaId: String,
        ): DownloadFailureReason {
            val fromException = finalException?.let(::downloadFailureReasonOf)
            return fromException ?: lastResolveFailures[mediaId] ?: DownloadFailureReason.STREAM_FAILED
        }

        private fun classifyException(throwable: Throwable): DownloadFailureReason =
            downloadFailureReasonOf(throwable) ?: DownloadFailureReason.STREAM_FAILED

        companion object {
            private const val TAG = "DownloadUtil"
            private const val DEFAULT_MAX_PARALLEL_DOWNLOADS = 4
            private const val PRELOAD_LOOKAHEAD = 3
            private const val PROGRESS_POLL_INTERVAL_MS = 1_000L
            private const val BATCH_SETTLE_MS = 4_000L
            // Higher retry count so a flaky connection on a large FLAC is retried
            // several times before the download is marked failed.
            private const val DEFAULT_MIN_RETRY_COUNT = 5
            private const val DOWNLOAD_WRITE_BUFFER_SIZE = 256 * 1024
            private const val DOWNLOAD_RESOLVE_TIMEOUT_SECONDS = 25L
            private const val RESOLVE_MAX_ATTEMPTS = 2
            private const val RESOLVE_RETRY_BASE_DELAY_MS = 750L
            private const val BATCH_SUMMARY_NOTIFICATION_ID = 2001
        }
    }

/** Constrói os [Requirements] do Media3 DownloadManager conforme as preferências Wi-Fi / Carregando. */
internal fun buildDownloadRequirements(
    wifiOnly: Boolean,
    chargingOnly: Boolean,
): Requirements {
    var flags = Requirements.NETWORK
    if (wifiOnly) flags = flags or Requirements.NETWORK_UNMETERED
    if (chargingOnly) flags = flags or Requirements.DEVICE_CHARGING
    return Requirements(flags)
}

/** Junta a leitura inicial do índice com o que o listener já publicou: o evento mais novo vence e o removido não volta. */
internal fun <T> mergeIndexSnapshot(
    index: Map<String, T>,
    live: Map<String, T>,
    removed: Set<String>,
): Map<String, T> = index.filterKeys { it !in removed } + live
