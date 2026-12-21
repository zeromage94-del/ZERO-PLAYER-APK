/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RunCatchingCancellableTest {
    @Test
    fun `results and failures work as in runCatching`() = runTest {
        assertEquals(1, runCatchingCancellable { 1 }.getOrNull())
        assertTrue(runCatchingCancellable { throw IOException() }.exceptionOrNull() is IOException)
    }

    @Test
    fun `a cancelled caller does not go on`() = runTest {
        var wentOn = false
        val job = launch {
            runCatchingCancellable { awaitCancellation() }
            wentOn = true
        }
        runCurrent()
        job.cancel()
        job.join()
        assertFalse(wentOn)
    }

    @Test
    fun `a cancellation from elsewhere is a failure of the call only`() = runTest {
        assertTrue(runCatchingCancellable { throw CancellationException("client closed") }.isFailure)
    }
}
