/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.ui.component.lyrics.YumaLyricsLine
import re.muwmix.yuma.ui.player.player_0.inlineIdleMs

class InlineLyricsIdleTest {
    private fun line(atMs: Long, instrumental: Boolean = false) =
        YumaLyricsLine(timeMs = atMs, endTimeMs = atMs + 1_000L, text = "x", isInstrumental = instrumental)

    private val lines = listOf(line(1_000L), line(10_000L, instrumental = true), line(20_000L))

    @Test
    fun `before the first line it sleeps until it`() = assertEquals(600L, inlineIdleMs(lines, 400L))

    @Test
    fun `a line that just came in still moves`() {
        assertEquals(0L, inlineIdleMs(lines, 1_000L))
        assertEquals(0L, inlineIdleMs(lines, 3_499L))
    }

    @Test
    fun `a settled line sleeps until the next one`() = assertEquals(6_500L, inlineIdleMs(lines, 3_500L))

    @Test
    fun `an instrumental break moves all along`() = assertEquals(0L, inlineIdleMs(lines, 18_000L))

    @Test
    fun `after the last line there is nothing to wait for`() = assertEquals(Long.MAX_VALUE, inlineIdleMs(lines, 30_000L))
}
