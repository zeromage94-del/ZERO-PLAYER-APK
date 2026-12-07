package moe.rukamori.archivetune.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlacDownloadWorkerThrottleTest {

    @Test
    fun emitsWhenBothWorkerAndGlobalIntervalsElapsed() {
        val t0 = 10_000_000_000L
        assertTrue(
            shouldEmitForegroundUpdate(
                nowNs = t0 + 2_000_000_000L,
                lastWorkerAtNs = t0,
                lastGlobalAtNs = t0 + 1_400_000_000L,
            ),
        )
    }

    @Test
    fun blocksSameWorkerBeforePerWorkerIntervalEvenWhenGlobalQuiet() {
        val t0 = 10_000_000_000L
        assertFalse(
            shouldEmitForegroundUpdate(
                nowNs = t0 + 1_500_000_000L,
                lastWorkerAtNs = t0,
                lastGlobalAtNs = t0,
            ),
        )
    }

    @Test
    fun blocksBurstAcrossParallelWorkersWithinGlobalWindow() {
        val t0 = 10_000_000_000L
        // Worker itself waited > 2s, but another worker notified 250ms ago (< 500ms global window).
        assertFalse(
            shouldEmitForegroundUpdate(
                nowNs = t0 + 2_500_000_000L,
                lastWorkerAtNs = t0,
                lastGlobalAtNs = t0 + 2_250_000_000L,
            ),
        )
    }
}
