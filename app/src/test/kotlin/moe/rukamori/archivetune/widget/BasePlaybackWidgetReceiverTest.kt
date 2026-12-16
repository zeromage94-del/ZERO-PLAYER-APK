package moe.rukamori.archivetune.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BasePlaybackWidgetReceiverTest {
    private class TestPlaybackWidgetReceiver(
        scopeProvider: () -> CoroutineScope,
        dispatcher: CoroutineDispatcher,
        timeoutMs: Long = UPDATE_TIMEOUT_MS,
        playbackUpdateAction: suspend (Context) -> Unit,
        glanceUpdateAction: suspend (Context) -> Unit = {},
    ) : BasePlaybackWidgetReceiver(
            scopeProvider = scopeProvider,
            dispatcher = dispatcher,
            timeoutMs = timeoutMs,
            playbackUpdateAction = playbackUpdateAction,
            glanceUpdateAction = glanceUpdateAction,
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
    fun `onUpdate catches errors and always finishes pending result`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val manager = mockk<AppWidgetManager>(relaxed = true)

        val receiver =
            spyk(
                TestPlaybackWidgetReceiver(
                    scopeProvider = { this },
                    dispatcher = dispatcher,
                    glanceUpdateAction = { throw RuntimeException("Glance error") },
                    playbackUpdateAction = { throw IllegalStateException("Service bind error") },
                ),
            )
        every { receiver.goAsync() } returns pendingResult

        receiver.onUpdate(context, manager, intArrayOf(1, 2))
        advanceUntilIdle()

        verify(exactly = 1) { receiver.goAsync() }
        verify(exactly = 1) { pendingResult.finish() }
    }

    @Test
    fun `onUpdate respects timeout and finishes pending result even when hung`() = runTest {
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
