/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import androidx.media3.exoplayer.offline.Download
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.DefaultContentMetadata
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.PlayerStreamClient
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.YouTubeClient
import moe.rukamori.archivetune.innertube.network.PlaybackAuthState
import moe.rukamori.archivetune.playback.engine.CACHED_ITAG_METADATA_KEY
import moe.rukamori.archivetune.utils.AuthScopedCacheValue
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.StreamUrlCache
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.utils.resolver.PinnedStreamFormat
import moe.rukamori.archivetune.utils.resolver.PlaybackStreamFetcher
import moe.rukamori.archivetune.utils.resolver.fetcher.PlaybackFallbackLadderResolver
import moe.rukamori.archivetune.utils.resolver.fetcher.PlaybackMetadataFetcher
import moe.rukamori.archivetune.utils.resolver.fetcher.VisionOsFastPathResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.TreeSet

class DownloadStreamGuardTest {
    private val id = "track"
    private val fingerprint = "auth_fp"
    private val visionUrl = "https://r1.googlevideo.com/videoplayback?itag=251&clen=400&c=VISIONOS&pot=secret"
    private val iosUrl = "https://r1.googlevideo.com/videoplayback?itag=251&clen=400&c=IOS"
    private val visionKey = StreamClientUtils.buildClientKey(YouTubeClient.VISIONOS)

    @Before
    fun setUp() {
        mockkStatic(Uri::class, SystemClock::class)
        every { SystemClock.elapsedRealtimeNanos() } returns 1_000L
        every { Uri.parse(any()) } answers {
            val value = firstArg<String>()
            mockk(relaxed = true) { every { this@mockk.toString() } returns value }
        }
        mockkObject(YouTube)
        every { YouTube.currentPlaybackAuthState() } returns authState()
        StreamUrlCache.clearPlaybackAuthCaches()
    }

    @After
    fun tearDown() {
        StreamUrlCache.clearPlaybackAuthCaches()
        unmockkAll()
    }

    private fun authState() =
        mockk<PlaybackAuthState>(relaxed = true) {
            every { fingerprint } returns this@DownloadStreamGuardTest.fingerprint
            every { hasPlaybackLoginContext } returns true
        }

    private fun rejected(code: Int, url: String = visionUrl) =
        HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), DataSpec.Builder().setUri(url).setKey(id).build(), ByteArray(0))

    /** Server that refuses every URL signed for VISIONOS, as googlevideo does with a blocked client. */
    private fun server(opened: MutableList<String>) =
        mockk<DataSource>(relaxed = true) {
            every { open(any()) } answers {
                val spec = firstArg<DataSpec>()
                val url = spec.uri.toString()
                opened += url
                if (url == visionUrl) throw rejected(403)
                400L
            }
        }

    /** Every DownloadManager retry used to open the dead URL again until the track failed. */
    @Test
    fun retryAfter403UsesAnotherClientInsteadOfTheDeadUrl() {
        val urls = DownloadStreamUrls()
        val opened = mutableListOf<String>()
        StreamUrlCache.putCachedStreamUrl(id, visionUrl, 251, 3_600, fingerprint)
        val source =
            ResolvingDataSource(
                RejectionReportingDataSource(server(opened)) { mediaId, url, code -> urls.onRejected(mediaId, url, code) },
            ) { spec ->
                val url =
                    urls["$id:AUTO"]?.url
                        ?: (if (StreamUrlCache.isStreamClientTemporarilyBlocked(id, visionKey, fingerprint)) iosUrl else visionUrl)
                            .also { urls["$id:AUTO"] = AuthScopedCacheValue(it, Long.MAX_VALUE, fingerprint) }
                spec.withUri(Uri.parse(url))
            }
        val spec = DataSpec.Builder().setUri(id).setKey(id).build()

        assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) { source.open(spec) }
        assertNull(urls["$id:AUTO"])
        assertNull(StreamUrlCache.getCachedStreamUrl(id))

        assertEquals(400L, source.open(spec))
        assertEquals(listOf(visionUrl, iosUrl), opened)
    }

    @Test
    fun serverErrorDropsTheUrlButKeepsTheClient() {
        val urls = DownloadStreamUrls()
        urls["$id:AUTO"] = AuthScopedCacheValue(visionUrl, Long.MAX_VALUE, fingerprint)
        urls["other:AUTO"] = AuthScopedCacheValue(iosUrl, Long.MAX_VALUE, fingerprint)

        urls.onRejected(id, visionUrl, 503)

        assertNull(urls["$id:AUTO"])
        assertNotNull(urls["other:AUTO"])
        assertFalse(StreamUrlCache.isStreamClientTemporarilyBlocked(id, visionKey, fingerprint))
    }

    /** The fast path asked VISIONOS first even right after its URL had been refused. */
    @Test
    fun blockedVisionOsIsSkippedByTheFastPath() {
        mockkObject(VisionOsFastPathResolver, PlaybackMetadataFetcher)
        val data = mockk<YTPlayerUtils.PlaybackData>()
        coEvery {
            VisionOsFastPathResolver.tryVisionOsFastPath(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns data
        coEvery { PlaybackMetadataFetcher.fetchMetadataForPlayback(any(), any(), any(), any(), any(), any()) } throws
            kotlinx.coroutines.CancellationException("past the fast path")

        fun resolve() =
            runBlocking {
                PlaybackFallbackLadderResolver.resolve(
                    videoId = id, playlistId = null, audioQuality = AudioQuality.AUTO, connectivityManager = mockk(relaxed = true),
                    preferredStreamClient = PlayerStreamClient.WEB_REMIX, networkMetered = false, pinnedFormat = null, allowVisionOs = true,
                )
            }

        assertSame(data, resolve())
        StreamUrlCache.markStreamClientFailed(id, visionKey, 403, fingerprint)
        assertThrows(kotlinx.coroutines.CancellationException::class.java) { resolve() }
        coVerify(exactly = 1) {
            VisionOsFastPathResolver.tryVisionOsFastPath(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun botDetectionEndsTheDownloadResolveAfterOneLadder() {
        mockkObject(PlaybackStreamFetcher)
        val manager = mockk<ConnectivityManager>()
        coEvery {
            PlaybackStreamFetcher.playerResponseForPlayback(any(), any(), any(), any(), any(), any(), any(), any())
        } returns Result.failure(YTPlayerUtils.BotDetectionPlaybackException(id, setOf("IOS")))

        val result = runBlocking { PlaybackStreamFetcher.playerResponseForDownload(id, null, AudioQuality.AUTO, manager) }

        assertTrue(isThrottled(result.exceptionOrNull()!!))
        coVerify(exactly = 1) {
            PlaybackStreamFetcher.playerResponseForPlayback(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun loginRequiredEndsTheDownloadResolveAfterOneLadder() {
        mockkObject(PlaybackStreamFetcher)
        val manager = mockk<ConnectivityManager>()
        coEvery {
            PlaybackStreamFetcher.playerResponseForPlayback(any(), any(), any(), any(), any(), any(), any(), any())
        } returns Result.failure(YTPlayerUtils.LoginRequiredForPlaybackException(id, "https://music.youtube.com/watch?v=$id", "Faça login"))

        val result = runBlocking { PlaybackStreamFetcher.playerResponseForDownload(id, null, AudioQuality.AUTO, manager) }

        assertEquals(DownloadFailureReason.LOGIN_REQUIRED, downloadFailureReasonOf(result.exceptionOrNull()!!))
        coVerify(exactly = 1) {
            PlaybackStreamFetcher.playerResponseForPlayback(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun pacerSpacesRequestsAndPausesTheWholeBatchOncePerBlock() {
        val pacer = DownloadPacer(spacingsMs = listOf(100), backoffsMs = listOf(1_000, 2_000), blockedMs = 5_000)
        assertEquals(listOf(0L, 100L, 200L), List(3) { pacer.reserveSlot(0) })

        // Three downloads refused together are one block.
        repeat(3) { pacer.onThrottled(10L + it) }
        assertEquals(1_000L, pacer.pauseRemainingMs(10))

        pacer.onThrottled(1_500)
        assertEquals(2_000L, pacer.pauseRemainingMs(1_500))
        assertFalse(pacer.isBlocked(3_500))

        pacer.onThrottled(3_600)
        assertTrue(pacer.isBlocked(3_601))
        assertFalse(pacer.isBlocked(8_600))
    }

    @Test
    fun pacerStartsOverAfterASuccess() {
        val pacer = DownloadPacer(backoffsMs = listOf(1_000, 2_000))
        pacer.onThrottled(0)
        pacer.onSuccess(500) // started before the pause: proves nothing
        pacer.onThrottled(1_000)
        assertEquals(2_000L, pacer.pauseRemainingMs(1_000))
        pacer.onSuccess(3_000)
        pacer.onThrottled(3_100)
        assertEquals(1_000L, pacer.pauseRemainingMs(3_100))
    }

    @Test
    fun pacerStartsFastSlowsDownOnRejectionsAndRecoversStepByStep() {
        val pacer = DownloadPacer(spacingsMs = listOf(200, 750, 1_500), backoffsMs = listOf(1_000))
        var now = 0L

        fun spacing(): Long {
            now += 60_000
            pacer.reserveSlot(now)
            return pacer.reserveSlot(now)
        }
        assertEquals(200L, spacing())

        // Parallel refusals of the same moment are one step; a 403 does not pause the batch.
        repeat(3) { pacer.onRejected(now + it) }
        assertEquals(0L, pacer.pauseRemainingMs(now))
        assertEquals(750L, spacing())
        pacer.onThrottled(now)
        assertEquals(1_000L, pacer.pauseRemainingMs(now))
        assertEquals(1_500L, spacing())
        pacer.onRejected(now)
        assertEquals(1_500L, spacing())

        repeat(DownloadPacer.SUCCESSES_TO_SPEED_UP - 1) { pacer.onSuccess(now) }
        assertEquals(1_500L, spacing())
        pacer.onSuccess(now)
        assertEquals(750L, spacing())
        repeat(DownloadPacer.SUCCESSES_TO_SPEED_UP) { pacer.onSuccess(now) }
        assertEquals(200L, spacing())
    }

    @Test
    fun preloadTakesTheNextTracksOnlyWhileEverySlotIsBusy() {
        val busy = List(4) { "d$it" to Download.STATE_DOWNLOADING }
        val queue = List(5) { "q$it" to Download.STATE_QUEUED }
        assertEquals(listOf("q0", "q1", "q2"), nextPreloadIds(busy + queue, parallelDownloads = 4, lookahead = 3))
        assertEquals(listOf("q0"), nextPreloadIds(busy + queue.take(1), parallelDownloads = 4, lookahead = 3))
        assertEquals(emptyList<String>(), nextPreloadIds(busy.drop(1) + queue, parallelDownloads = 4, lookahead = 3))
    }

    /** DownloadManager retries only IOException: these two used to fail the track at the first try. */
    @Test
    fun transientResolveErrorsAreRetriedAndLoginErrorsAreNot() {
        assertTrue(asDownloadException(YTPlayerUtils.BadStreamPlayerResponseException(id)) is IOException)
        assertTrue(asDownloadException(YTPlayerUtils.BotDetectionPlaybackException(id, emptySet())) is IOException)
        val login = YTPlayerUtils.LoginRequiredForPlaybackException(id, "https://music.youtube.com", "Sign in")
        assertSame(login, asDownloadException(login))
    }

    @Test
    fun failureDescriptionTellsStatusAndClientWithoutTheUrl() {
        val http = describeDownloadFailure(IOException("wrapped", rejected(403)))
        assertTrue(http, http.startsWith("HTTP 403 client=VISIONOS@"))
        assertFalse(http, http.contains("secret"))

        assertEquals("bot detection on IOS", describeDownloadFailure(IOException(YTPlayerUtils.BotDetectionPlaybackException(id, setOf("IOS")))))
        assertEquals("IOException: unable to reach <url> now", describeDownloadFailure(IOException("unable to reach $visionUrl now")))
        assertEquals("unknown", describeDownloadFailure(null))
    }

    private fun cache(bytes: Boolean, itag: Int?, length: Long = 400L): Cache {
        var metadata = DefaultContentMetadata.EMPTY
        var spans = if (bytes) TreeSet(listOf(CacheSpan(id, 0L, 100L))) else TreeSet()
        val mutations = ContentMetadataMutations()
        if (bytes) ContentMetadataMutations.setContentLength(mutations, length)
        itag?.let { mutations.set(CACHED_ITAG_METADATA_KEY, it.toLong()) }
        metadata = metadata.copyWithMutationsApplied(mutations)
        return mockk(relaxed = true) {
            every { getCachedSpans(id) } answers { spans }
            every { getContentMetadata(id) } answers { metadata }
            every { applyContentMetadataMutations(id, any()) } answers { metadata = metadata.copyWithMutationsApplied(secondArg()) }
            every { removeResource(id) } answers {
                spans = TreeSet()
                metadata = DefaultContentMetadata.EMPTY
            }
        }
    }

    @Test
    fun resumedDownloadAsksForTheFormatItAlreadyHas() {
        assertEquals(PinnedStreamFormat(251, 400L), partialDownloadFormat(cache(bytes = true, itag = 251), id))
        assertNull(partialDownloadFormat(cache(bytes = false, itag = 251), id))
        assertNull(partialDownloadFormat(cache(bytes = true, itag = null), id))
    }

    @Test
    fun downloadRestartsWhenOnlyAnotherFormatIsAvailable() {
        val download = cache(bytes = true, itag = 251)
        val player = cache(bytes = false, itag = null)
        val mp4 = "https://r1.googlevideo.com/videoplayback?itag=140&clen=390&c=IOS"

        assertThrows(IOException::class.java) { prepareDownloadFormat(download, player, id, mp4) }
        verify { download.removeResource(id) }
        prepareDownloadFormat(download, player, id, mp4) // the retry starts clean

        val same = cache(bytes = true, itag = 251)
        prepareDownloadFormat(same, player, id, iosUrl)
        verify(exactly = 0) { same.removeResource(any()) }
    }

    @Test
    fun everyKnownFailureHasItsOwnReason() {
        fun reasonOf(cause: Throwable) = downloadFailureReasonOf(IOException("Source error", cause))

        assertEquals(DownloadFailureReason.ACCESS_DENIED, reasonOf(rejected(403)))
        assertEquals(DownloadFailureReason.RATE_LIMITED, reasonOf(rejected(429)))
        assertEquals(DownloadFailureReason.TIMED_OUT, reasonOf(SocketTimeoutException("timeout")))
        assertEquals(DownloadFailureReason.NO_CONNECTION, reasonOf(UnknownHostException("host")))
        assertEquals(DownloadFailureReason.STORAGE_UNAVAILABLE, reasonOf(Cache.CacheException("no space")))
        assertEquals(
            DownloadFailureReason.STORAGE_UNAVAILABLE,
            reasonOf(IOException("write failed: ENOSPC (No space left on device)")),
        )
        assertEquals(
            DownloadFailureReason.MATCH_FAILED,
            reasonOf(IllegalStateException("Unable to match Spotify track")),
        )
        assertNull(reasonOf(rejected(500)))
    }

    @Test
    fun savedReasonsComeBackAndUnknownOnesAreIgnored() {
        val saved = mapOf("a" to "RATE_LIMITED", "b" to "FROM_ANOTHER_VERSION", "c" to null)

        assertEquals(mapOf("a" to DownloadFailureReason.RATE_LIMITED), savedFailureReasons(saved))
    }

    @Test
    fun playerCacheOfAnotherFormatDoesNotContinueADownload() {
        assertFalse(playerCacheContinuesDownload(cache(true, 140), cache(true, 251), id))
        assertFalse(playerCacheContinuesDownload(cache(true, 140), cache(true, null), id))
        assertTrue(playerCacheContinuesDownload(cache(true, 251), cache(true, 251), id))

        val fresh = cache(false, null)
        assertTrue(playerCacheContinuesDownload(fresh, cache(true, 251), id))
        assertEquals(251L, fresh.getContentMetadata(id).get(CACHED_ITAG_METADATA_KEY, -1L))
    }
}
