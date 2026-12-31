package re.muwmix.yuma.ui

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressTickerTest {
    private val player = mockk<Player>()
    private var shown = 74_000L
    private val scope = TestScope()
    private val ticker =
        ProgressTicker(
            coroutineScope = scope,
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

    @Test
    fun `nothing is read while the app is off screen`() {
        var position = 1_000L
        every { player.currentPosition } answers { position }
        every { player.duration } returns 308_000L
        ticker.manageTicker(isPlaying = true)
        scope.advanceTimeBy(300)
        assertEquals(1_000L, shown)

        ticker.onScreenVisible(false)
        scope.advanceTimeBy(300)
        position = 60_000L
        scope.advanceTimeBy(5_000)
        assertEquals(1_000L, shown)

        ticker.onScreenVisible(true)
        scope.runCurrent()
        assertEquals(60_000L, shown)
        ticker.manageTicker(isPlaying = false)
    }
}
