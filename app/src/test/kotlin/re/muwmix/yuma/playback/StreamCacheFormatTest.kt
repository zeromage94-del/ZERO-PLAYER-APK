/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.DefaultContentMetadata
import androidx.media3.exoplayer.ExoPlayer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.response.PlayerResponse
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.engine.CACHED_ITAG_METADATA_KEY
import re.muwmix.yuma.playback.engine.PrefetchCacheSpec
import re.muwmix.yuma.playback.engine.PrefetchDataSourceFactories
import re.muwmix.yuma.playback.engine.StreamPrefetcher
import re.muwmix.yuma.playback.engine.UnreadableDownloads
import re.muwmix.yuma.playback.engine.itagFromStreamUrl
import re.muwmix.yuma.playback.engine.prepareCachedStreamFormat
import re.muwmix.yuma.playback.engine.validateLegacyCacheKeyAcrossCaches
import re.muwmix.yuma.playback.engine.ytStreamCacheKey
import re.muwmix.yuma.playback.recovery.RecoveryDecision
import re.muwmix.yuma.playback.resolvers.persistPlaybackFormat
import re.muwmix.yuma.playback.resolvers.resolveFromMemoryUrlPolicy
import re.muwmix.yuma.playback.resolvers.resolveYtTargetDataKey
import re.muwmix.yuma.playback.service.createPlaybackRecoveryEngine
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.utils.StreamUrlCache
import re.muwmix.yuma.utils.YTPlayerUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap

/** One cache key per track: bytes of a WebM and of an MP4 under it ended in "No valid varint length mask found". */
@OptIn(ExperimentalCoroutinesApi::class)
class StreamCacheFormatTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val service = mockk<MusicService>(relaxed = true)
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val contentLengths = ConcurrentHashMap<String, Long>()
    private val playerStore = FakeCacheStore()
    private val downloadStore = FakeCacheStore()
    private val mediaId = "track"
    private val key = ytStreamCacheKey(mediaId)

    /** Spans and content metadata kept like SimpleCache does: removing a resource drops both. */
    private class FakeCacheStore {
        val spans = HashMap<String, TreeSet<CacheSpan>>()
        val metadata = HashMap<String, DefaultContentMetadata>()
        val cache: Cache =
            mockk(relaxed = true) {
                every { getCachedSpans(any()) } answers { spans[firstArg()] ?: TreeSet() }
                every { getContentMetadata(any()) } answers { metadata[firstArg()] ?: DefaultContentMetadata.EMPTY }
                every { applyContentMetadataMutations(any(), any()) } answers {
                    metadata[firstArg()] = (metadata[firstArg()] ?: DefaultContentMetadata.EMPTY).copyWithMutationsApplied(secondArg())
                }
                every { removeResource(any()) } answers {
                    spans.remove(firstArg<String>())
                    metadata.remove(firstArg<String>())
                }
            }

        fun put(
            key: String,
            itag: Int? = null,
            length: Long? = null,
            bytes: Long = 1_000L,
            file: java.io.File? = null,
        ) {
            spans[key] = TreeSet(listOf(CacheSpan(key, 0L, bytes, 0L, file)))
            val mutations = ContentMetadataMutations()
            itag?.let { mutations.set(CACHED_ITAG_METADATA_KEY, it.toLong()) }
            length?.let { ContentMetadataMutations.setContentLength(mutations, it) }
            cache.applyContentMetadataMutations(key, mutations)
        }

        fun itag(key: String) = (metadata[key] ?: DefaultContentMetadata.EMPTY).get(CACHED_ITAG_METADATA_KEY, -1L)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkStatic(Uri::class, SystemClock::class, android.os.Process::class)
        every { android.os.Process.setThreadPriority(any()) } returns Unit
        every { SystemClock.elapsedRealtime() } returns 1_000L
        every { SystemClock.elapsedRealtimeNanos() } returns 1_000L
        every { Uri.parse(any()) } answers {
            val value = firstArg<String>()
            mockk(relaxed = true) {
                every { this@mockk.toString() } returns value
                every { scheme } returns value.substringBefore("://", "").ifEmpty { null }
            }
        }
        mockkObject(YouTube, SpotifyPlaybackResolver)
        every { YouTube.currentPlaybackAuthState() } returns mockk { every { fingerprint } returns "auth_fp" }
        StreamUrlCache.clearPlaybackAuthCaches()

        every { service.playerCache } returns playerStore.cache
        every { service.downloadCache } returns downloadStore.cache
        every { service.database } returns database
        every { service.contentLengthCache } returns contentLengths
        every { service.currentMediaMetadata } returns MutableStateFlow<MediaMetadata?>(null)
        every { service.actualPlaybackSources } returns MutableStateFlow(emptyMap())
        every { service.currentPlaybackSource } returns PlaybackSource.YT_MUSIC
        every { service.isNetworkConnected } returns MutableStateFlow(true)
        every { service.scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { database.getFormatById(any()) } returns null
    }

    @After
    fun tearDown() {
        UnreadableDownloads.remove(mediaId)
        UnreadableDownloads.remove("yt-corrupt")
        StreamUrlCache.clearPlaybackAuthCaches()
        unmockkAll()
        Dispatchers.resetMain()
    }

    private val baseSpec get() = DataSpec.Builder().setUri(mediaId).setKey(mediaId).build()

    private fun playbackData(itag: Int, mimeType: String, length: Long) =
        YTPlayerUtils.PlaybackData(
            audioConfig = null,
            videoDetails = null,
            playbackTracking = null,
            format =
                mockk<PlayerResponse.StreamingData.Format>(relaxed = true) {
                    every { this@mockk.itag } returns itag
                    every { this@mockk.mimeType } returns mimeType
                    every { contentLength } returns length
                    every { bitrate } returns 128_000
                    every { audioSampleRate } returns 48_000
                },
            streamUrl = "https://yt.example/videoplayback?itag=$itag",
            streamExpiresInSeconds = 3_600,
            authFingerprint = "auth_fp",
        )

    private fun persist(itag: Int, mimeType: String, length: Long): DataSpec =
        service.persistPlaybackFormat(baseSpec, mediaId, "${mediaId}_YT_MUSIC", null, playbackData(itag, mimeType, length))

    @Test
    fun switchingFromWebmToMp4DiscardsTheCachedWebmBytes() {
        playerStore.put(key, itag = 251, length = 4_000_000L)
        contentLengths[key] = 4_000_000L

        val spec = persist(140, "audio/mp4; codecs=\"mp4a.40.2\"", 3_500_000L)

        assertEquals(key, spec.key)
        assertNull(playerStore.spans[key])
        assertEquals(140L, playerStore.itag(key))
        assertEquals(3_500_000L, contentLengths[key])
        assertEquals(-1L, ContentMetadata.getContentLength(playerStore.cache.getContentMetadata(key)))
    }

    @Test
    fun resumingTheSameFormatKeepsTheCachedBytes() {
        playerStore.put(key, itag = 251, length = 4_000_000L)

        persist(251, "audio/webm; codecs=\"opus\"", 4_000_000L)

        verify(exactly = 0) { playerStore.cache.removeResource(any()) }
    }

    /** Two Opus itags share container and codec, so the header check alone could not tell them apart. */
    @Test
    fun anotherItagInTheSameContainerAlsoDiscardsTheBytes() {
        playerStore.put(key, itag = 251, length = 4_000_000L)

        persist(250, "audio/webm; codecs=\"opus\"", 2_000_000L)

        assertNull(playerStore.spans[key])
    }

    @Test
    fun bytesFromOlderVersionsStayOnlyWhenTheirLengthProvesTheSameFile() {
        playerStore.put(key, length = 4_000_000L)
        assertFalse(prepareCachedStreamFormat(playerStore.cache, key, 251, 4_000_000L))
        assertEquals(251L, playerStore.itag(key))

        playerStore.put("unknown")
        assertTrue(prepareCachedStreamFormat(playerStore.cache, "unknown", 251, 4_000_000L))
    }

    @Test
    fun urlFromMemoryWithAnotherItagDoesNotContinueTheCachedFile() {
        playerStore.put(key, itag = 251, length = 4_000_000L)
        contentLengths[key] = 4_000_000L
        StreamUrlCache.putCachedStreamUrl(mediaId, "https://yt.example/a.mp4", 140, 3_600, "auth_fp")

        val spec =
            service.resolveFromMemoryUrlPolicy(baseSpec, mediaId, "auth_fp", PlaybackSource.YT_MUSIC, null, null)

        assertEquals("https://yt.example/a.mp4", spec?.uri.toString())
        assertNull(playerStore.spans[key])
        assertNull(contentLengths[key])
    }

    @Test
    fun streamOfAnotherFormatIsNotWrittenOverTheDownload() {
        val webm = folder.newFile().apply { writeBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 1, 2, 3, 4)) }
        downloadStore.put(mediaId, length = 4_000_000L, file = webm)

        assertEquals(mediaId, service.resolveYtTargetDataKey(mediaId, 4_000_000L))
        assertEquals(key, service.resolveYtTargetDataKey(mediaId, 3_500_000L))
        verify(exactly = 0) { downloadStore.cache.removeResource(any()) }
    }

    @Test
    fun extractorUrlsTellTheirItag() {
        assertEquals(251, itagFromStreamUrl("https://r1.googlevideo.com/videoplayback?expire=1&itag=251&clen=9"))
        assertEquals(140, itagFromStreamUrl("https://r1.googlevideo.com/videoplayback/itag/140/clen/9"))
        assertEquals(0, itagFromStreamUrl("https://extractor.example/api/play/abc"))
    }

    @Test
    fun prefetchDoesNotAppendToBytesOfAnotherFormat() {
        playerStore.put(key, itag = 251, length = 4_000_000L)
        StreamUrlCache.putCachedStreamUrl(mediaId, "https://yt.example/a.mp4", 140, 3_600, "auth_fp")
        every { database.getFormatById("${mediaId}_YT_MUSIC") } returns
            FormatEntity(
                id = "${mediaId}_YT_MUSIC", itag = 140, mimeType = "audio/mp4", codecs = "mp4a.40.2", bitrate = 128_000,
                sampleRate = 44_100, contentLength = 3_500_000L, loudnessDb = null, playbackUrl = null,
            )
        val connectivity =
            mockk<ConnectivityManager>(relaxed = true) {
                every { getNetworkCapabilities(any()) } returns
                    mockk<NetworkCapabilities> { every { hasTransport(any()) } returns false }
                every { isActiveNetworkMetered } returns false
            }
        val delegate =
            mockk<StreamPrefetcher.Delegate>(relaxed = true) {
                every { isPlaying } returns true
                every { connectivityManager } returns connectivity
                every { currentPlaybackSource } returns PlaybackSource.YT_MUSIC
                every { preferredStreamClient } returns PlayerStreamClient.ANDROID_VR
                every { isSourceFullyCached(any(), any()) } returns false
                every { database } returns this@StreamCacheFormatTest.database
            }
        val prefetcher =
            StreamPrefetcher(
                PrefetchCacheSpec(
                    downloadStore.cache, playerStore.cache, ConcurrentHashMap(), mockk(relaxed = true),
                    ConcurrentHashMap(), contentLengths, ConcurrentHashMap(),
                ),
                PrefetchDataSourceFactories(mockk(relaxed = true), mockk(relaxed = true)),
                CoroutineScope(Dispatchers.Unconfined),
                delegate,
            )

        prefetcher.prefetchMedia(mediaId, MediaItem.Builder().setMediaId(mediaId).build())

        assertNull(playerStore.spans[key])
        assertEquals(140L, playerStore.itag(key))
        // P1-9: pre-loaded audio is temporary and may only touch the player cache, which has a size limit.
        verify { playerStore.cache.getCachedBytes(key, 0L, any()) }
        verify(exactly = 0) { downloadStore.cache.getCachedBytes(any(), any(), any()) }
        verify(exactly = 0) { downloadStore.cache.startReadWrite(any(), any(), any()) }
        verify(exactly = 0) { downloadStore.cache.applyContentMetadataMutations(any(), any()) }
    }

    private class LoaderError(cause: Throwable) :
        PlaybackException("Source error", cause, ERROR_CODE_IO_UNSPECIFIED, mockk(relaxed = true), 0L)

    private fun varintError(): PlaybackException {
        val cause = IllegalStateException("No valid varint length mask found")
        cause.stackTrace = arrayOf(StackTraceElement("androidx.media3.extractor.mkv.VarintReader", "readUnsignedVarint", null, 0))
        return LoaderError(IOException("Unexpected IllegalStateException: No valid varint length mask found", cause))
    }

    /** The queue item is `spotify:<id>` but URL and bytes live under the YouTube id: the purge used to miss them. */
    @Test
    fun corruptCacheOfASpotifyTrackIsPurgedUnderItsYouTubeIdAndPlayedAgain() {
        val placeholder = "spotify:corrupt"
        val youtubeId = "yt-corrupt"
        val streamKey = ytStreamCacheKey(youtubeId)
        SpotifyPlaceholders.register(listOf(MediaMetadata(placeholder, "Song", emptyList(), 180)))
        coEvery { SpotifyPlaybackResolver.resolveToMetadata(any(), any(), any(), any()) } returns
            MediaMetadata(youtubeId, "Song", emptyList(), 180)
        runBlocking { SpotifyPlaceholders.resolve(placeholder, database) }
        playerStore.put(streamKey, itag = 251, length = 4_000_000L)
        contentLengths[streamKey] = 4_000_000L
        StreamUrlCache.putCachedStreamUrl(youtubeId, "https://yt.example/a.webm", 251, 3_600, "auth_fp")
        val player =
            mockk<ExoPlayer>(relaxed = true) {
                every { currentMediaItem } returns MediaItem.Builder().setMediaId(placeholder).build()
                every { currentMediaItemIndex } returns 3
                every { mediaItemCount } returns 4
                every { currentPosition } returns 42_000L
                every { playWhenReady } returns true
                every { playbackState } returns Player.STATE_IDLE
            }
        every { service.player } returns player
        every { service.playbackStreamRecoveryTracker } returns
            re.muwmix.yuma.playback.recovery.PlaybackStreamRecoveryTracker()

        val decision = service.createPlaybackRecoveryEngine().onPlayerError(varintError())

        assertEquals(RecoveryDecision.Retry, decision)
        verify(timeout = 5_000) { player.prepare() }
        verifyOrder {
            playerStore.cache.removeResource(streamKey)
            player.seekTo(3, 42_000L)
            player.prepare()
        }
        assertNull(contentLengths[streamKey])
        verify { service.invalidatePlaybackUrlCache(youtubeId) }
        assertNull(StreamUrlCache.getCachedStreamUrl(youtubeId))
    }

    /** The header of a damaged download is usually fine, so the retry opened the same file again. */
    @Test
    fun retryAfterACorruptDownloadStreamsInsteadOfReopeningIt() {
        val webm = folder.newFile().apply { writeBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 1, 2, 3, 4)) }
        downloadStore.put(mediaId, length = 8L, bytes = 8L, file = webm)
        assertTrue(validateLegacyCacheKeyAcrossCaches(downloadStore.cache, playerStore.cache, mediaId, PlaybackSource.YT_MUSIC))

        UnreadableDownloads.add(mediaId)

        assertFalse(validateLegacyCacheKeyAcrossCaches(downloadStore.cache, playerStore.cache, mediaId, PlaybackSource.YT_MUSIC))
        assertEquals(key, service.resolveYtTargetDataKey(mediaId, 8L))
        verify(exactly = 0) { downloadStore.cache.removeResource(any()) }
    }

    /**
     * Regressão do crash v2.0.65: resolver placeholder Spotify em `Dispatchers.IO` não pode ler
     * `delegate.isPlaying` (ExoPlayer) na thread de IO — precisa voltar para `mainDispatcher`.
     */
    @Test
    fun prefetchAroundOnSpotifyPlaceholderReturnsToMainThreadBeforeReadingPlayerIsPlaying() {
        val placeholder = "spotify:prefetch_thread_safe"
        val resolvedYtId = "yt-prefetch-safe"
        SpotifyPlaceholders.register(listOf(MediaMetadata(placeholder, "Safe Song", emptyList(), 200)))
        coEvery { SpotifyPlaybackResolver.resolveToMetadata(any(), any(), any(), any()) } returns
            MediaMetadata(resolvedYtId, "Safe Song", emptyList(), 200)

        val mainThreadRef = AtomicReference<Thread?>(null)
        val fakeMainExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "fake-main").also { mainThreadRef.set(it) }
            }
        val fakeMain = fakeMainExecutor.asCoroutineDispatcher()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val wrongThreadError = AtomicReference<Throwable?>(null)
        val prefetched = CountDownLatch(1)
        try {
            val connectivity =
                mockk<ConnectivityManager>(relaxed = true) {
                    every { getNetworkCapabilities(any()) } returns
                        mockk<NetworkCapabilities> { every { hasTransport(any()) } returns false }
                    every { isActiveNetworkMetered } returns false
                }
            val nextItem = MediaItem.Builder().setMediaId(placeholder).build()
            val delegate =
                mockk<StreamPrefetcher.Delegate>(relaxed = true) {
                    every { isPlaying } answers {
                        val current = Thread.currentThread()
                        if (current !== mainThreadRef.get()) {
                            val err = IllegalStateException("Player accessed on wrong thread: ${current.name}")
                            wrongThreadError.compareAndSet(null, err)
                            throw err
                        }
                        true
                    }
                    every { nextMediaItemIndex } returns 1
                    every { mediaItemCount } returns 2
                    every { repeatMode } returns Player.REPEAT_MODE_OFF
                    every { getMediaItemAt(1) } returns nextItem
                    every { connectivityManager } returns connectivity
                    every { currentPlaybackSource } returns PlaybackSource.YT_MUSIC
                    every { preferredStreamClient } returns PlayerStreamClient.ANDROID_VR
                    every { isSourceFullyCached(resolvedYtId, PlaybackSource.YT_MUSIC) } answers {
                        prefetched.countDown()
                        true
                    }
                    every { database } returns this@StreamCacheFormatTest.database
                }
            val prefetcher =
                StreamPrefetcher(
                    cacheSpec =
                        PrefetchCacheSpec(
                            downloadStore.cache, playerStore.cache, ConcurrentHashMap(), mockk(relaxed = true),
                            ConcurrentHashMap(), contentLengths, ConcurrentHashMap(),
                        ),
                    dataSourceFactories = PrefetchDataSourceFactories(mockk(relaxed = true), mockk(relaxed = true)),
                    scope = ioScope,
                    delegate = delegate,
                    mainDispatcher = fakeMain,
                )

            runBlocking {
                withContext(fakeMain) {
                    prefetcher.prefetchAround(0)
                }
            }

            assertTrue("prefetchMedia deveria ter sido acionado após resolver o placeholder", prefetched.await(5, TimeUnit.SECONDS))
            assertNull("delegate.isPlaying foi acessado fora da main thread", wrongThreadError.get())
        } finally {
            ioScope.cancel()
            fakeMain.close()
            fakeMainExecutor.shutdownNow()
        }
    }
}
