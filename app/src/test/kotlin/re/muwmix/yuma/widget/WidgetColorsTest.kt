package re.muwmix.yuma.widget

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.ui.theme.ZeroSkin

/** Whatever the cover, the text and the icons of the widgets stay readable. */
class WidgetColorsTest {
    private val covers =
        buildList {
            val steps = (0..10).map { it / 10f }
            for (red in steps) for (green in steps) for (blue in steps) add(Color(red, green, blue))
        }

    private fun assertContrast(minimum: Float, name: String, pair: (WidgetColors) -> Pair<Color, Color>) {
        for (skin in ZeroSkin.entries) for (cover in covers) {
            val (first, second) = pair(widgetColorsFrom(cover, skin.widgetPalette(cover)))
            val ratio = contrastRatio(first, second)
            assertTrue("$skin $name: $ratio on $cover", ratio >= minimum)
        }
    }

    @Test
    fun textIsReadable() {
        assertContrast(7f, "title") { it.onSurface to it.surface }
        assertContrast(4.5f, "artist") { it.onSurfaceVariant to it.surface }
        assertContrast(4.5f, "artist over the cover") { it.onSurface to it.container }
    }

    @Test
    fun controlsStandOut() {
        assertContrast(4.5f, "pause icon") { it.surface to it.accent }
        assertContrast(7f, "active play/pause button") { it.surface to it.onSurface }
        assertContrast(3f, "play icon") { it.onSurface to it.strongContainer }
        assertContrast(3f, "progress") { it.accent to it.surface }
    }

    @Test
    fun widgetsFollowTheThemeOfTheApp() {
        assertEquals("receiver", widgetTheme(dynamicTheme = false, customThemeColor = "receiver"))
        assertEquals("zero", widgetTheme(dynamicTheme = null, customThemeColor = null))
        assertEquals("zero", widgetTheme(dynamicTheme = true, customThemeColor = "receiver"))
        assertEquals("zero", widgetTheme(dynamicTheme = false, customThemeColor = "#ED5564"))
    }
}
