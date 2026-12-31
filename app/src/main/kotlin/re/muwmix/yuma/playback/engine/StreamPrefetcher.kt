/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */
package re.muwmix.yuma.playback.engine

import re.muwmix.yuma.flaccore.streaming.LosslessLookupException
import re.muwmix.yuma.playback.PlaybackTiming
import re.muwmix.yuma.playback.history.remotePlaybackTrackingUrl

import re.muwmix.yuma.playback.MusicService

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.firstOrNull
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.constants.*
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.*
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.moriextractor.StreamingExtractionManager
import re.muwmix.yuma.playback.crossfade.isFullyCached
import re.muwmix.yuma.playback.resolvers.LosslessStreamResolver
import re.muwmix.yuma.playback.resolvers.StreamUrlCache
import re.muwmix.yuma.playback.resolvers.effectiveSource
import re.muwmix.yuma.playback.resolvers.isLossyStreamCodec
import re.muwmix.yuma.playback.resolvers.mimeTypeForQobuzStream
import re.muwmix.yuma.playback.resolvers.resolveExtractorCookies
import re.muwmix.yuma.playback.resolvers.resolveExtractorGvsToken
import re.muwmix.yuma.playback.resolvers.resolveExtractorPoToken
import re.muwmix.yuma.playback.resolvers.resolveFlacKeyMetadataLength
import re.muwmix.yuma.playback.resolvers.resolvePreservedFlacContentLength
import re.muwmix.yuma.playback.resolvers.shouldBypassFlac
import re.muwmix.yuma.playback.resolvers.toYouTubeWatchUrl
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.StreamUrlCache as YouTubeStreamUrlCache
import re.muwmix.yuma.utils.AuthScopedCacheValue
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.resolver.PinnedStreamFormat
import re.muwmix.yuma.utils.getAsync
import re.muwmix.yuma.utils.isLocalMediaId
import re.muwmix.yuma.utils.retryWithoutPlaybackLoginContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import okhttp3.OkHttpClient
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "StreamPrefetcher"
private const val EXTRACTOR_CACHE_FINGERPRINT_PREFIX = "archivetune_extractor:"
private const val EXTRACTOR_CACHE_TTL_MS = 5 * 60 * 1000L

internal class PrefetchCacheSpec(
    /** Só leitura (metadata de tamanho); o prefetch nunca grava no cache permanente de downloads. */
    val downloadCache: Cache,
    /** Cache LRU do player: destino exclusivo do pré-carregamento. */
    val playerCache: Cache,
    val extractorPlaybackUrlCache: ConcurrentHashMap<String, AuthScopedCacheValue>, val losslessUrlCache: StreamUrlCache,
    val remotePlaybackTrackingUrlCache: ConcurrentHashMap<String, String>, val contentLengthCache: ConcurrentHashMap<String, Long>,
    val audioNormalizationFactorCache: ConcurrentHashMap<String, Float>,
)

internal class PrefetchDataSourceFactories(val mediaOkHttpClient: OkHttpClient, val extractorMediaOkHttpClient: OkHttpClient)

internal class StreamPrefetcher(
    private val cacheSpec: PrefetchCacheSpec,
    private val dataSourceFactories: PrefetchDataSourceFactories,
    private val scope: CoroutineScope,
    private val delegate: Delegate,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val prefetchContext: CoroutineContext = EmptyCoroutineContext,
) {
    interface Delegate {
        val context: Context
        val isPlaying: Boolean; val playWhenReady: Boolean; val nextMediaItemIndex: Int; val mediaItemCount: Int; val repeatMode: Int
        fun getMediaItemAt(index: Int): MediaItem?
        val connectivityManager: ConnectivityManager?; fun isLowDataModeActive(): Boolean; fun isTrackFullyCached(mediaId: String): Boolean
        fun isSourceFullyCached(mediaId: String, source: PlaybackSource): Boolean
        fun pinnedStreamFormat(mediaId: String): PinnedStreamFormat?
        val isLowDataEnabled: Boolean; val currentPlaybackSource: PlaybackSource; val preferredStreamClient: PlayerStreamClient
        val audioQuality: AudioQuality; val enableMemoryCache: Boolean
        val database: MusicDatabase; val streamingExtractionManager: StreamingExtractionManager
        val losslessStreamResolver: LosslessStreamResolver; val dataStore: DataStore<Preferences>
        fun createTransientSong(metadata: MediaMetadata): Song
        val audioNormalizationEnabled: Boolean
        fun calculateAudioNormalization(format: FormatEntity): Float
        fun kickOffTrackAnalysis(mediaId: String, mediaItem: MediaItem?)
    }

    private var prefetchJob: Job? = null
    private var placeholderResolveJob: Job? = null
    private val prefetchTimelineGeneration = AtomicLong(0L)
    private val resolvingPrefetchMediaIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var activePrefetchMediaId: String? = null; @Volatile private var activeCacheWriter: CacheWriter? = null

    fun cancelPrefetch() {
        prefetchTimelineGeneration.incrementAndGet()
        activePrefetchMediaId?.let { id ->
            if (re.muwmix.yuma.BuildConfig.DEBUG) {
                PlaybackTiming.markPrefetchEnd(id)
            }
        }
        activePrefetchMediaId = null
        activeCacheWriter?.cancel(); activeCacheWriter = null
        placeholderResolveJob?.cancel(); placeholderResolveJob = null
        prefetchJob?.cancel(); prefetchJob = null
        resolvingPrefetchMediaIds.clear()
    }

    fun prefetchAround(currentIndex: Int) {
        if (!delegate.isPlaying) return
        val nextIndex = delegate.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex < 0 || nextIndex >= delegate.mediaItemCount || delegate.repeatMode == REPEAT_MODE_ONE || nextIndex == currentIndex) return
        val nextMediaItem = runCatching { delegate.getMediaItemAt(nextIndex) }.getOrNull() ?: return
        val mediaId = nextMediaItem.mediaId.ifBlank { nextMediaItem.metadata?.id.orEmpty() }
        if (mediaId.isBlank() || mediaId.isLocalMediaId() || mediaId.startsWith("/") || mediaId.contains(".m3u8", ignoreCase = true)) return
        if (SpotifyPlaceholders.isPlaceholder(mediaId)) {
            nextMediaItem.metadata?.let { meta ->
                if (SpotifyPlaceholders.metadataFor(mediaId) == null) {
                    SpotifyPlaceholders.register(listOf(meta))
                }
            }
            // Com streaming via Qobuz/Comunidade (320 kbps ou FLAC), pré-carrega direto pelo placeholder Spotify
            // sem gastar chamada de busca no YouTube Music.
            if (
                delegate.currentPlaybackSource == PlaybackSource.FLAC &&
                delegate.preferredStreamClient != PlayerStreamClient.ARCHIVETUNE_EXTRACTOR &&
                !delegate.isLowDataEnabled
            ) {
                prefetchMedia(mediaId, nextMediaItem)
                return
            }
            // Pré-resolve o próximo placeholder Spotify em segundo plano e volta à thread principal antes
            // de consultar o ExoPlayer (`delegate.isPlaying`) e disparar `prefetchMedia`.
            val targetGen = prefetchTimelineGeneration.get()
            placeholderResolveJob?.cancel()
            placeholderResolveJob =
                scope.launch(Dispatchers.IO) {
                    if (prefetchTimelineGeneration.get() != targetGen) return@launch
                    val resolved =
                        runCatching {
                            SpotifyPlaceholders.resolve(
                                placeholderId = mediaId,
                                database = delegate.database,
                                priority = re.muwmix.yuma.spotify.MatchPriority.UPCOMING,
                            )
                        }.getOrNull() ?: return@launch
                    withContext(mainDispatcher) {
                        if (prefetchTimelineGeneration.get() != targetGen || !delegate.isPlaying) return@withContext
                        prefetchMedia(resolved.id, nextMediaItem)
                    }
                }
            return
        }
        val directUri = nextMediaItem.localConfiguration?.uri
        if (directUri != null) {
            val scheme = directUri.scheme?.lowercase(Locale.US)
            if (scheme in setOf("content", "file", "android.resource")) return
            if ((scheme == "http" || scheme == "https") && directUri.toString().let { it.contains(".m3u8", true) || it.contains("manifest", true) }) return
        }
        prefetchMedia(mediaId, nextMediaItem)
    }

    fun prefetchMedia(
        mediaId: String,
        nextMediaItem: MediaItem,
    ) {
        if (!delegate.isPlaying) return
        val cm = delegate.connectivityManager ?: return
        val activeNetwork = cm.activeNetwork ?: return
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return
        val isMetered = cm.isActiveNetworkMetered || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val carModeOpen = CarMode.isOpen.value
        if (isMetered && delegate.isLowDataModeActive()) return
        if (activePrefetchMediaId == mediaId && prefetchJob?.isActive == true) return

        val metadata = nextMediaItem.metadata
        val initialSource = delegate.currentPlaybackSource
        val initialLowData = delegate.isLowDataEnabled

        // A verificação de cache completo (LazyCache / SimpleCache) roda dentro de prefetchContext (IO)
        // para não inicializar o índice de cache em disco na Main Thread (StrictMode DiskReadViolation).
        cancelPrefetch()
        if (!resolvingPrefetchMediaIds.add(mediaId)) return
        activePrefetchMediaId = mediaId
        if (re.muwmix.yuma.BuildConfig.DEBUG) {
            PlaybackTiming.markPrefetchStart(mediaId)
        }
        val targetGeneration = prefetchTimelineGeneration.get()
        val streamClient = delegate.preferredStreamClient
        val quality = delegate.audioQuality

        prefetchJob = scope.launch(prefetchContext) {
            try {
                if (targetGeneration != prefetchTimelineGeneration.get() || !isActive) return@launch
                val carLightweight =
                    if (carModeOpen) {
                        runCatching { delegate.dataStore.getAsync(CarLightweightStreamingKey, true) }.getOrDefault(true)
                    } else {
                        false
                    }
                if (isMetered && carLightweight) return@launch
                val bypassFlac =
                    shouldBypassFlac(
                        lowData = initialLowData,
                        metered = isMetered,
                        carLightweightStreaming = carLightweight,
                    )
                val effectiveSource = effectiveSource(source = initialSource, shouldBypassFlac = bypassFlac)
                if (delegate.isSourceFullyCached(mediaId, effectiveSource)) return@launch
                val cacheKey = "${mediaId}_${effectiveSource.name}"
                var ytItag: Int? = null; var ytContentLength: Long? = null
                var downloadUrl: String? = null; var targetCacheKey = streamCacheKey(mediaId, effectiveSource); var downloadClient = dataSourceFactories.mediaOkHttpClient
                val requestHeaders = mutableMapOf<String, String>()

                if (streamClient == PlayerStreamClient.ARCHIVETUNE_EXTRACTOR && re.muwmix.yuma.BuildConfig.EXTRACTOR_BEARER.isNotBlank()) {
                    val authState = YouTube.currentPlaybackAuthState()
                    val streamUrl = delegate.streamingExtractionManager.extractAudioUrl(mediaId.toYouTubeWatchUrl(), authState.resolveExtractorPoToken(), null, authState.resolveExtractorGvsToken())
                    if (targetGeneration != prefetchTimelineGeneration.get() || !isActive) return@launch
                    val cacheValue = AuthScopedCacheValue(streamUrl, System.currentTimeMillis() + EXTRACTOR_CACHE_TTL_MS, EXTRACTOR_CACHE_FINGERPRINT_PREFIX + authState.fingerprint)
                    cacheSpec.extractorPlaybackUrlCache[mediaId] = cacheValue
                    downloadUrl = streamUrl
                    ytItag = itagFromStreamUrl(streamUrl)
                    targetCacheKey = ytStreamCacheKey(mediaId)
                    downloadClient = dataSourceFactories.extractorMediaOkHttpClient
                } else {
                    var resolvedFlac = false
                    if (!bypassFlac && effectiveSource == PlaybackSource.FLAC) {
                        val flacQuality =
                            runCatching { delegate.dataStore.getAsync(FlacStreamingQualityKey, FlacQuality.CD.name) }
                                .getOrDefault(FlacQuality.CD.name)
                                .toEnum(FlacQuality.CD)
                        val song = delegate.database.song(mediaId).firstOrNull() ?: metadata?.let { delegate.createTransientSong(it) }
                        if (song != null) {
                            val cachedFlac =
                                if (delegate.enableMemoryCache) {
                                    cacheSpec.losslessUrlCache.get(cacheKey)?.takeIf { cached ->
                                        !isLossyStreamCodec(cached.codec)
                                    }
                                } else {
                                    null
                                }
                            // Prefetch em background respeita o rate limiter do Qobuz (caminho "ForDownload").
                            val flacResult =
                                cachedFlac ?: try {
                                    delegate.losslessStreamResolver.resolveForDownload(song, flacQuality)
                                } catch (e: LosslessLookupException) {
                                    // A fonte não respondeu agora: pré-carrega pelo YouTube, como quando a faixa não existe lá.
                                    Timber.tag(TAG).d(e, "FLAC prefetch lookup unanswered: %s", mediaId)
                                    null
                                }
                            if (flacResult != null && flacResult.url.isNotBlank()) {
                                if (targetGeneration != prefetchTimelineGeneration.get() || !isActive) return@launch
                                if (delegate.enableMemoryCache) {
                                    cacheSpec.losslessUrlCache.put("${mediaId}_${PlaybackSource.FLAC.name}", flacResult)
                                }
                                if (flacResult.origin in listOf("qobuz", "qbdlx")) {
                                    requestHeaders["User-Agent"] = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                                }
                                val flacTargetKey = flacStreamCacheKey(mediaId)
                                val flacFormatId = "${mediaId}_${PlaybackSource.FLAC.name}"
                                val newIsLossy = isLossyStreamCodec(flacResult.codec)
                                val previousFormat = runCatching { delegate.database.getFormatById(flacFormatId) }.getOrNull()
                                val previousWasLossy = previousFormat?.let { isLossyStreamCodec(it.codecs, it.mimeType) }
                                val codecSwitched = previousWasLossy != null && previousWasLossy != newIsLossy
                                if (codecSwitched) {
                                    runCatching { cacheSpec.playerCache.removeResource(flacTargetKey) }
                                    cacheSpec.contentLengthCache.remove(flacTargetKey)
                                }
                                val inMemoryLength = if (codecSwitched) null else cacheSpec.contentLengthCache[flacTargetKey]
                                val metadataLength =
                                    if (codecSwitched) 0L else resolveFlacKeyMetadataLength(flacTargetKey, listOf(cacheSpec.playerCache, cacheSpec.downloadCache))
                                val externalLength = inMemoryLength?.takeIf { it > 0L } ?: metadataLength

                                delegate.database.transaction {
                                    val existing = getFormatById(flacFormatId)
                                    val existingIsLossy = existing?.let { isLossyStreamCodec(it.codecs, it.mimeType) }
                                    val preservedLength =
                                        if (codecSwitched || (existingIsLossy != null && existingIsLossy != newIsLossy)) {
                                            0L
                                        } else {
                                            resolvePreservedFlacContentLength(
                                                targetKey = flacTargetKey,
                                                existingLength = existing?.contentLength,
                                                inMemoryLength = externalLength,
                                            )
                                        }
                                    if (preservedLength > 0L) {
                                        cacheSpec.contentLengthCache[flacTargetKey] = preservedLength
                                    }
                                    val flacFormat = FormatEntity(
                                        id = flacFormatId,
                                        itag = 0,
                                        mimeType = mimeTypeForQobuzStream(flacResult.codec),
                                        codecs = flacResult.codec?.takeIf { it.isNotBlank() } ?: if (newIsLossy) "mp3" else "flac",
                                        // FormatEntity.bitrate é em bps (igual aos formatos do YouTube).
                                        bitrate = (flacResult.bitrateKbps ?: if (newIsLossy) 320 else 0) * 1000,
                                        sampleRate = flacResult.sampleRateHz,
                                        contentLength = preservedLength,
                                        loudnessDb = existing?.loudnessDb,
                                        perceptualLoudnessDb = existing?.perceptualLoudnessDb,
                                        playbackUrl = flacResult.url,
                                        bitsPerSample = if (newIsLossy) null else (flacResult.bitsPerSample ?: existing?.bitsPerSample),
                                    )
                                    upsert(flacFormat)
                                }
                                resolvedFlac = true; downloadUrl = flacResult.url; targetCacheKey = flacTargetKey
                            }
                        }
                    }
                    if (!resolvedFlac && !SpotifyPlaceholders.isPlaceholder(mediaId)) {
                        if (delegate.isSourceFullyCached(mediaId, PlaybackSource.YT_MUSIC)) {
                            delegate.kickOffTrackAnalysis(mediaId, nextMediaItem)
                            return@launch
                        }
                        val authFingerprint = YouTube.currentPlaybackAuthState().fingerprint
                        val cached = YouTubeStreamUrlCache.getValidCachedStreamUrl(mediaId, authFingerprint)
                        val storedFormat = if (cached != null) {
                            delegate.database.getFormatById("${mediaId}_${PlaybackSource.YT_MUSIC.name}")
                        } else null
                        if (cached != null && storedFormat != null && storedFormat.itag == cached.itag) {
                            downloadUrl = cached.url
                            ytItag = cached.itag; ytContentLength = storedFormat.contentLength
                            targetCacheKey = ytStreamCacheKey(mediaId)
                        } else {
                            val prefetchQuality =
                                when {
                                    delegate.isLowDataEnabled && isMetered -> AudioQuality.LOW
                                    carLightweight -> AudioQuality.HIGH
                                    bypassFlac -> AudioQuality.LOW
                                    else -> quality
                                }
                            val res = delegate.context.retryWithoutPlaybackLoginContext {
                                YTPlayerUtils.playerResponseForPlayback(mediaId, null, prefetchQuality, cm, streamClient, isMetered, delegate.pinnedStreamFormat(mediaId))
                            }.getOrNull()
                            if (res != null) {
                                if (targetGeneration != prefetchTimelineGeneration.get() || !isActive) return@launch
                                res.playbackTracking?.remotePlaybackTrackingUrl()?.let { cacheSpec.remotePlaybackTrackingUrlCache[mediaId] = it }
                                val format = res.format
                                val len = format.contentLength ?: 0L
                                val codecs = format.mimeType.substringAfter("codecs=", "").removeSurrounding("\"").substringBefore("\"")
                                if (len > 0L) {
                                    cacheSpec.contentLengthCache[ytStreamCacheKey(mediaId)] = len
                                }
                                val formatEntity = FormatEntity(id = "${mediaId}_${PlaybackSource.YT_MUSIC.name}", itag = format.itag, mimeType = format.mimeType.split(";")[0], codecs = codecs, bitrate = format.displayBitrate, sampleRate = format.audioSampleRate, contentLength = len, loudnessDb = res.audioConfig?.loudnessDb, perceptualLoudnessDb = res.audioConfig?.perceptualLoudnessDb, playbackUrl = res.playbackTracking?.videostatsPlaybackUrl?.baseUrl)
                                if (delegate.audioNormalizationEnabled) {
                                    cacheSpec.audioNormalizationFactorCache[mediaId] = delegate.calculateAudioNormalization(formatEntity)
                                }
                                delegate.database.query { upsert(formatEntity) }
                                YouTubeStreamUrlCache.putCachedStreamUrl(
                                    mediaId = mediaId,
                                    url = res.streamUrl,
                                    itag = format.itag,
                                    expiresInSeconds = res.streamExpiresInSeconds,
                                    authFingerprint = res.authFingerprint,
                                )
                                downloadUrl = res.streamUrl
                                ytItag = format.itag; ytContentLength = format.contentLength
                                targetCacheKey = ytStreamCacheKey(mediaId)
                            }
                        }
                    }
                }

                if (targetGeneration != prefetchTimelineGeneration.get() || !isActive) return@launch
                // Pré-carregamento é temporário: vai para o playerCache (LRU configurado pelo usuário),
                // nunca para o downloadCache permanente (sem eviction).
                val cache = cacheSpec.playerCache

                val resolvedSource =
                    if (targetCacheKey == flacStreamCacheKey(mediaId)) PlaybackSource.FLAC else PlaybackSource.YT_MUSIC
                if (downloadUrl.isNullOrBlank() || delegate.isSourceFullyCached(mediaId, resolvedSource)) {
                    if (delegate.isSourceFullyCached(mediaId, resolvedSource)) delegate.kickOffTrackAnalysis(mediaId, nextMediaItem)
                    return@launch
                }

                // Um parcial de outro itag sob a mesma chave viraria um arquivo com dois formatos misturados.
                ytItag?.let { prepareCachedStreamFormat(cache, targetCacheKey, it, ytContentLength) }

                val dataSpec = DataSpec.Builder().setUri(downloadUrl.toUri()).setKey(targetCacheKey).apply {
                    if (requestHeaders.isNotEmpty()) setHttpRequestHeaders(requestHeaders)
                }.build()
                val cacheDataSource = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(OkHttpDataSource.Factory(downloadClient))
                    .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache).setBufferSize(256 * 1024))
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()

                val writer = CacheWriter(cacheDataSource, dataSpec, ByteArray(128 * 1024), null).also { activeCacheWriter = it }
                Timber.tag(TAG).d("Prefetch start: mediaId=$mediaId, key=$targetCacheKey")
                try {
                    writer.cache()
                    if (targetGeneration == prefetchTimelineGeneration.get() && isActive) {
                        Timber.tag(TAG).d("Prefetch finish: mediaId=$mediaId, key=$targetCacheKey")
                        if (delegate.isTrackFullyCached(mediaId)) delegate.kickOffTrackAnalysis(mediaId, nextMediaItem)
                    }
                } finally {
                    if (activeCacheWriter === writer) activeCacheWriter = null
                    runCatching { cacheDataSource.close() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).d(e, "Prefetch skipped: %s", mediaId)
            } finally {
                if (re.muwmix.yuma.BuildConfig.DEBUG) {
                    PlaybackTiming.markPrefetchEnd(mediaId)
                }
                if (activePrefetchMediaId == mediaId) activePrefetchMediaId = null
                resolvingPrefetchMediaIds.remove(mediaId)
            }
        }
    }
}
