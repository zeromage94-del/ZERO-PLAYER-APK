package moe.rukamori.archivetune.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPauseMorphTest {
    private fun xs(p: FloatArray) = p.filterIndexed { i, _ -> i % 2 == 0 }
    private fun ys(p: FloatArray) = p.filterIndexed { i, _ -> i % 2 == 1 }

    @Test
    fun playIsATriangleSplitInTwo() {
        val p = PlayPauseMorph.points(0f)
        // a metade direita fecha na ponta: dois vértices iguais
        assertEquals(p[10], p[12], 1e-6f)
        assertEquals(p[11], p[13], 1e-6f)
        // as metades se encontram na mesma aresta
        assertEquals(p[2], p[8], 1e-6f)
        assertEquals(p[4], p[14], 1e-6f)
    }

    @Test
    fun pauseIsTwoSeparateBars() {
        val p = PlayPauseMorph.points(1f)
        val leftMaxX = xs(p.copyOfRange(0, 8)).max()
        val rightMinX = xs(p.copyOfRange(8, 16)).min()
        assertTrue("barras separadas", rightMinX - leftMaxX > 0.1f)
        assertEquals(ys(p).min(), 0.21f, 1e-4f)
        assertEquals(ys(p).max(), 0.79f, 1e-4f)
    }

    @Test
    fun staysInsideTheIconAndClampsProgress() {
        for (i in -2..12) {
            val p = PlayPauseMorph.points(i / 10f)
            assertTrue(p.all { it in 0f..1f })
        }
        assertEquals(PlayPauseMorph.points(-1f).toList(), PlayPauseMorph.points(0f).toList())
        assertEquals(PlayPauseMorph.points(2f).toList(), PlayPauseMorph.points(1f).toList())
    }
}
