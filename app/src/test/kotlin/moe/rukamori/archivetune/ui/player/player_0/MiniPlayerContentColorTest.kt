package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniPlayerContentColorTest {
    @Test
    fun contentIsReadableOverEveryBackground() {
        for (step in 0..255) {
            val background = Color(step, step, step)
            val text = miniPlayerContentColor(background).compositeOver(background)
            val ratio = contrast(text, background)
            assertTrue("gray $step: $ratio", ratio >= 3.7f)
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
