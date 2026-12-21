/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.crossmix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartLatencyTest {
    @Test
    fun `a learnt latency survives being stored`() {
        assertEquals(124.0, startLatencyFromStore(startLatencyToStore(123.6))!!, 0.0)
    }

    @Test
    fun `nothing learnt stays unknown`() {
        assertNull(startLatencyFromStore(null))
        assertNull(startLatencyToStore(Double.NaN))
        assertNull(startLatencyToStore(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `values outside the range are held to it on both sides`() {
        assertEquals(0L, startLatencyToStore(-40.0))
        assertEquals(800L, startLatencyToStore(5_000.0))
        assertEquals(0.0, startLatencyFromStore(-1L)!!, 0.0)
        assertEquals(800.0, startLatencyFromStore(Long.MAX_VALUE)!!, 0.0)
    }
}
