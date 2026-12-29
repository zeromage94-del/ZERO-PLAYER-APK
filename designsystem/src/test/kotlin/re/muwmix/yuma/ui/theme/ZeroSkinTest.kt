package re.muwmix.yuma.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroSkinTest {
    @Test
    fun `every theme is found again by the value it saves`() {
        ZeroSkin.entries.forEach { assertEquals(it, ZeroSkin.fromPreference(it.preferenceValue)) }
        assertEquals(ZeroTheme.PREFERENCE_VALUE, ZeroSkin.ZERO.preferenceValue)
    }

    @Test
    fun `a loose colour is not a theme`() {
        listOf("", "default", "#ED5564", "seedPalette:abc").forEach { assertNull(it, ZeroSkin.fromPreference(it)) }
    }

    @Test
    fun `only the default theme follows the light mode`() {
        assertEquals(listOf(ZeroSkin.ZERO), ZeroSkin.entries.filterNot { it.isDarkOnly })
    }

    @Test
    fun `the default theme and loose colours keep the corners of the design system`() {
        listOf(0.dp, ZeroRadius.Small, ZeroRadius.Medium, ZeroRadius.Large, ZeroRadius.Sheet).forEach { radius ->
            assertEquals(radius, ZeroSkin.ZERO.corner(radius))
            assertEquals(radius, (null as ZeroSkin?).corner(radius))
        }
    }

    @Test
    fun `an accent taken from any cover is readable on every surface`() {
        val steps = (0..5).map { it / 5f }
        for (red in steps) for (green in steps) for (blue in steps) {
            val seed = Color(red, green, blue)
            val palette = ZeroPalette.Eclipse.withAccent(seed)
            palette.surfaces.forEach { surface ->
                assertTrue("$seed on $surface", contrast(palette.gold, surface) >= 4.5f)
                assertTrue("$seed strong on $surface", contrast(palette.goldStrong, surface) >= 4.5f)
            }
            assertTrue("$seed onGold", contrast(palette.onGold, palette.gold) >= 4.5f)
            assertTrue("$seed goldStrong on goldTint", contrast(palette.goldStrong, palette.goldTint) >= 4.5f)
            assertTrue("$seed text on goldTint", contrast(palette.text, palette.goldTint) >= 4.5f)
        }
    }
}
