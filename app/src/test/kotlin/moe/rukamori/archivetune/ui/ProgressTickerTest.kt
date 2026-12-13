package moe.rukamori.archivetune.ui

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressTickerTest {
    private val player = mockk<Player>()
    private var shown = 74_000L
    private val ticker =
        ProgressTicker(
            coroutineScope = TestScope(),
            audioPlayerProvider = { player },
            updatePlaybackProgress = { shown = it },
            updateDuration = {},
            onLyricsProgressUpdate = {},
        )

    @Test
    fun `a jump while paused shows the new position`() {
        every { player.currentPosition } returns 0L
        every { player.duration } returns 308_000L
        ticker.manageTicker(isPlaying = false)
        ticker.syncPosition()
        assertEquals(0L, shown)
    }

    @Test
    fun `a jump does not move the bar under the finger`() {
        every { player.currentPosition } returns 0L
        every { player.duration } returns 308_000L
        ticker.onSeekStarted()
        ticker.syncPosition()
        assertEquals(74_000L, shown)
    }
}
