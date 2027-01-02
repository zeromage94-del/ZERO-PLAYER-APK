package re.muwmix.yuma.ui.motion

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneMathTest {
    @Test
    fun `the light goes around the Z and comes back to where it started`() {
        assertClose(ZeroMark.outline.first(), ZeroMark.pointAt(0f))
        assertClose(ZeroMark.pointAt(0f), ZeroMark.pointAt(1f))
        assertClose(ZeroMark.pointAt(0.25f), ZeroMark.pointAt(1.25f))
        // O rastro fica atrás da luz, então no começo da volta ele pede posições negativas.
        assertClose(ZeroMark.pointAt(0.9f), ZeroMark.pointAt(-0.1f))
    }

    @Test
    fun `the light moves at the same pace on every side of the Z`() {
        val step = 1f / 400f
        val paces = (0 until 400).map { (ZeroMark.pointAt((it + 1) * step) - ZeroMark.pointAt(it * step)).getDistance() }

        // Numa quina a distância em linha reta é menor que a percorrida, nunca maior.
        val pace = paces.max()
        assertTrue(paces.count { it > pace * 0.98f } > 380)
    }

    @Test
    fun `a light enters and leaves without a cut`() {
        assertEquals(0f, envelope(0f), 0.001f)
        assertEquals(1f, envelope(0.5f), 0.001f)
        assertEquals(0f, envelope(1f), 0.001f)
        assertEquals(0f, envelope(1.4f), 0.001f)
    }

    @Test
    fun `each piece of the loader lights up when the light passes by it`() {
        repeat(5) { index ->
            assertEquals(1f, ringLight(index, 5, index / 5f), 0.001f)
            assertEquals(ringLight(index, 5, 0f), ringLight(index, 5, 1f), 0.001f)
        }
        assertEquals(0f, ringLight(0, 5, 0.5f), 0f)
    }

    @Test
    fun `ring angles start at the top and go clockwise`() {
        val center = Offset(10f, 10f)
        assertClose(Offset(10f, 5f), pointOnRing(center, 5f, 0f))
        assertClose(Offset(15f, 10f), pointOnRing(center, 5f, 90f))
        assertClose(Offset(10f, 15f), pointOnRing(center, 5f, 180f))
    }

    private fun assertClose(
        expected: Offset,
        actual: Offset,
    ) = assertTrue("expected $expected, was $actual", (expected - actual).getDistance() < 0.001f)
}
