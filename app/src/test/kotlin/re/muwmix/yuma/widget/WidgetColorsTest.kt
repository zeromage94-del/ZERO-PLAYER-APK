package re.muwmix.yuma.widget

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whatever the cover, the text and the icons of the widgets stay readable. */
class WidgetColorsTest {
    private val covers =
        buildList {
            val steps = (0..10).map { it / 10f }
            for (red in steps) for (green in steps) for (blue in steps) add(Color(red, green, blue))
        }

    private fun assertContrast(minimum: Float, name: String, pair: (WidgetColors) -> Pair<Color, Color>) {
        for (cover in covers) {
            val (first, second) = pair(widgetColorsFrom(cover))
            val ratio = contrastRatio(first, second)
            assertTrue("$name: $ratio on $cover", ratio >= minimum)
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
}
