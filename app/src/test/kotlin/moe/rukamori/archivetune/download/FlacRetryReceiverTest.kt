package moe.rukamori.archivetune.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FlacRetryReceiverTest {
    @Test
    fun `onReceive catches exception from retryAllFailed and still calls pending finish`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val intent = mockk<Intent>(relaxed = true)
        var invoked = false

        val receiver =
            spyk(
                FlacRetryReceiver(
                    scopeProvider = { this },
                    dispatcher = dispatcher,
                    retryAction = {
                        invoked = true
                        throw IllegalStateException("Simulated retry failure")
                    },
                ),
            )
        every { receiver.goAsync() } returns pendingResult

        receiver.onReceive(context, intent)
        advanceUntilIdle()

        assertTrue(invoked)
        verify(exactly = 1) { receiver.goAsync() }
        verify(exactly = 1) { pendingResult.finish() }
    }

    @Test
    fun `onReceive executes retryAction and finishes pending result on success`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val intent = mockk<Intent>(relaxed = true)
        var invoked = false

        val receiver =
            spyk(
                FlacRetryReceiver(
                    scopeProvider = { this },
                    dispatcher = dispatcher,
                    retryAction = { invoked = true },
                ),
            )
        every { receiver.goAsync() } returns pendingResult

        receiver.onReceive(context, intent)
        advanceUntilIdle()

        assertTrue(invoked)
        verify(exactly = 1) { pendingResult.finish() }
    }
}
