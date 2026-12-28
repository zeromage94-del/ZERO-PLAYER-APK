package re.muwmix.yuma.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BasePlaybackWidgetReceiverTest {
    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>(), any()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }
    private class TestPlaybackWidgetReceiver(
        scopeProvider: () -> CoroutineScope,
        dispatcher: CoroutineDispatcher,
        timeoutMs: Long = UPDATE_TIMEOUT_MS,
        playbackUpdateAction: suspend (Context) -> Unit,
    ) : BasePlaybackWidgetReceiver(
            scopeProvider = scopeProvider,
            dispatcher = dispatcher,
            timeoutMs = timeoutMs,
            playbackUpdateAction = playbackUpdateAction,
        ) {
        override val glanceAppWidget: GlanceAppWidget = mockk(relaxed = true)

        override fun notifySuperOnEnabled(context: Context) = Unit
    }

    @Test
    fun `onEnabled calls goAsync and finishes pending result`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        var playbackUpdated = false

        val receiver =
            spyk(
                TestPlaybackWidgetReceiver(
                    scopeProvider = { this },
                    dispatcher = dispatcher,
                    playbackUpdateAction = { playbackUpdated = true },
                ),
            )
        every { receiver.goAsync() } returns pendingResult

        receiver.onEnabled(context)
        advanceUntilIdle()

        assertTrue(playbackUpdated)
        verify(exactly = 1) { receiver.goAsync() }
        verify(exactly = 1) { pendingResult.finish() }
    }

    @Test
    fun `onUpdate delegates Glance update to super and catches playback sync errors`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val manager = mockk<AppWidgetManager>(relaxed = true)
        var attempted = false

        val receiver =
            spyk(
                TestPlaybackWidgetReceiver(
                    scopeProvider = { this },
                    dispatcher = dispatcher,
                    playbackUpdateAction = {
                        attempted = true
                        throw IllegalStateException("Service bind error")
                    },
                ),
            )
        every { receiver.goAsync() } returns pendingResult

        receiver.onUpdate(context, manager, intArrayOf(1, 2))
        advanceUntilIdle()

        assertTrue(attempted)
        verify(exactly = 1) { receiver.goAsync() }
        verify(exactly = 1) { pendingResult.finish() }
    }

    @Test
    fun `onUpdate respects timeout on playback sync and does not double-call goAsync`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val manager = mockk<AppWidgetManager>(relaxed = true)

        val receiver =
            spyk(
                TestPlaybackWidgetReceiver(
                    scopeProvider = { this },
                    dispatcher = dispatcher,
                    timeoutMs = 500L,
                    playbackUpdateAction = { delay(60_000L) },
                ),
            )
        every { receiver.goAsync() } returns pendingResult

        receiver.onUpdate(context, manager, intArrayOf(42))
        advanceUntilIdle()

        verify(exactly = 1) { receiver.goAsync() }
        verify(exactly = 1) { pendingResult.finish() }
    }

    @Test
    fun `all four playback widget receivers extend BasePlaybackWidgetReceiver`() {
        assertTrue(BasePlaybackWidgetReceiver::class.java.isAssignableFrom(PlaybackCapsuleWidgetReceiver::class.java))
        assertTrue(BasePlaybackWidgetReceiver::class.java.isAssignableFrom(PlaybackCommandWidgetReceiver::class.java))
        assertTrue(BasePlaybackWidgetReceiver::class.java.isAssignableFrom(PlaybackDeckWidgetReceiver::class.java))
        assertTrue(BasePlaybackWidgetReceiver::class.java.isAssignableFrom(PlaybackSpotlightWidgetReceiver::class.java))
    }
}
