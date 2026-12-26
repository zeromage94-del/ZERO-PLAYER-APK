package re.muwmix.yuma.playback.crossmix

import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.playback.smart.TrackAnalyzer
import java.util.concurrent.atomic.AtomicInteger

@UnstableApi
@OptIn(ExperimentalCoroutinesApi::class)
class CrossmixDirectorTest {
    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.d(any(), any()) } returns 0
        every { Log.e(any(), any()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    @Test
    fun `cancelPending cancels child lyrics and analysis tasks spawned by prepareTransition`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val startedChildren = AtomicInteger(0)
        val cancelledChildren = AtomicInteger(0)

        val itemA = MediaItem.Builder().setMediaId("track-A").build()
        val itemB = MediaItem.Builder().setMediaId("track-B").build()

        val player = mockk<ExoPlayer>(relaxed = true) {
            every { currentMediaItem } returns itemA
            every { duration } returns 180_000L
            every { getMediaItemAt(1) } returns itemB
        }

        val host = mockk<CrossmixDirector.Host>(relaxed = true) {
            every { currentPlayer } returns player
            every { crossmixBlocker() } returns null
            every { nextIndex() } returns 1
            coEvery { lyrics(any()) } coAnswers {
                startedChildren.incrementAndGet()
                try {
                    awaitCancellation()
                } catch (e: CancellationException) {
                    cancelledChildren.incrementAndGet()
                    throw e
                }
            }
        }

        val analyzer = mockk<TrackAnalyzer>(relaxed = true) {
            every { getCached(any()) } returns null
            coEvery { getOrFetchCached(any()) } coAnswers {
                startedChildren.incrementAndGet()
                try {
                    awaitCancellation()
                } catch (e: CancellationException) {
                    cancelledChildren.incrementAndGet()
                    throw e
                }
            }
        }

        val director = CrossmixDirector(
            scope = CoroutineScope(dispatcher),
            host = host,
            trackAnalyzer = analyzer,
        )

        director.schedule()
        runCurrent()

        assertEquals("Expected 2 lyrics + 2 analysis child tasks to start", 4, startedChildren.get())

        director.cancelPending()
        runCurrent()

        assertEquals("All 4 child tasks must be cancelled immediately when cancelPending() runs", 4, cancelledChildren.get())
    }
}
