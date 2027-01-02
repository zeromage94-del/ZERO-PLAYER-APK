package re.muwmix.yuma.ui.skin

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinMotionTest {
    @Test
    fun `the sky never runs out, however far the list scrolls`() {
        for (distance in listOf(0f, -30f, -90_000f, 45f, 90_000f)) {
            val offset = parallaxOffset(distance, height = 2_400f, depth = 0.07f)
            assertTrue("$distance: $offset", offset > -2_400f && offset <= 0f)
        }
        assertEquals(-7f, parallaxOffset(-100f, height = 2_400f, depth = 0.07f), 0.001f)
        assertEquals(0f, parallaxOffset(-100f, height = 0f, depth = 0.07f), 0f)
    }

    @Test
    fun `the tube rests at both ends and never goes past full light`() {
        assertEquals(0f, tubeWarmth(0f), 0f)
        assertEquals(1f, tubeWarmth(1f), 0.001f)
        assertTrue((0..100).all { tubeWarmth(it / 100f) in 0f..1f })
    }

    @Test
    fun `the new theme covers the whole screen from any touch`() {
        for (touch in listOf(Offset.Zero, Offset(1_080f, 2_400f), Offset(540f, 1_200f), Offset(200f, 2_000f))) {
            val radius = farthestCorner(touch, width = 1_080f, height = 2_400f)
            val corners = listOf(Offset.Zero, Offset(1_080f, 0f), Offset(0f, 2_400f), Offset(1_080f, 2_400f))
            assertTrue("$touch", corners.all { (it - touch).getDistance() <= radius + 0.01f })
        }
    }
}
