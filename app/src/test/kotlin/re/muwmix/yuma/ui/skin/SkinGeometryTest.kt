package re.muwmix.yuma.ui.skin

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinGeometryTest {
    @Test
    fun `the stars of the Z stay on its outline`() {
        assertEquals(28, ZLogoStars.size)
        assertEquals(ZLogoOutline.first(), ZLogoStars.first())
        ZLogoStars.forEach { star -> assertTrue("$star", distanceToOutline(star) < 0.001f) }
    }

    @Test
    fun `the Z fades on the left, where the section titles are`() {
        val byX = ZLogoStars.sortedBy { it.x }.map(::zVisibility)

        assertEquals(byX.sorted(), byX)
        assertTrue(byX.first() < 0.2f)
        assertEquals(1f, byX.last(), 0.001f)
    }

    @Test
    fun `the glow goes once around the Z and comes back to the start`() {
        val count = ZLogoStars.size
        repeat(count) { index ->
            assertEquals(1f, waveStrength(index, count, (index + 0.5f) / count), 0.001f)
            assertEquals(waveStrength(index, count, 0f), waveStrength(index, count, 1f), 0.001f)
        }
        assertEquals(0f, waveStrength(0, count, 0.5f), 0f)
    }

    @Test
    fun `the sky is always the same and fits the screen`() {
        assertEquals(150, StarField.size)
        StarField.forEach { star ->
            assertTrue(star.x in 0f..1f && star.y in 0f..1f)
            assertTrue(star.alpha in 0f..1f && star.radiusDp > 0f)
        }
        assertTrue(StarField.count { it.isTwinkling } in 8..16)
    }

    @Test
    fun `the seek wire passes through every star and never leaves the bar`() {
        SeekStars.forEach { star -> assertEquals(star.y, seekWireHeight(star.x), 0.001f) }
        (0..200).forEach { step -> assertTrue(abs(seekWireHeight(step / 200f)) <= 1f) }
        assertEquals(SeekStars.first().y, seekWireHeight(-1f), 0.001f)
        assertEquals(SeekStars.last().y, seekWireHeight(2f), 0.001f)
    }

    private fun distanceToOutline(point: Offset): Float =
        ZLogoOutline.indices.minOf { index ->
            val from = ZLogoOutline[index]
            val side = ZLogoOutline[(index + 1) % ZLogoOutline.size] - from
            val along = ((point - from).x * side.x + (point - from).y * side.y) / side.getDistanceSquared()
            (point - (from + side * along.coerceIn(0f, 1f))).getDistance()
        }
}
