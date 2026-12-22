package re.muwmix.yuma.playback.host

import androidx.media3.common.Player
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdvancedSleepTimerTest {
    private val player = mockk<Player>(relaxed = true)

    @Test
    fun `volume falls over the last seconds and comes back after the pause`() = runTest {
        val gains = mutableListOf<Float>()
        val timer = AdvancedSleepTimer(this, player, fadeEnabled = { true }, onFade = gains::add)

        timer.start(1)
        advanceTimeBy(29_000)
        assertTrue(gains.isEmpty())

        advanceTimeBy(30_999)
        val falling = gains.toList()
        assertEquals(falling.sortedDescending(), falling)
        assertTrue(falling.last() < 0.01f)
        verify(exactly = 0) { player.pause() }

        advanceUntilIdle()
        verify(exactly = 1) { player.pause() }
        assertEquals(1f, gains.last())
        assertEquals(0L, timer.remainingSeconds.value)
    }

    @Test
    fun `cancelling during the fade gives the volume back at once`() = runTest {
        val gains = mutableListOf<Float>()
        val timer = AdvancedSleepTimer(this, player, fadeEnabled = { true }, onFade = gains::add)

        timer.start(1)
        advanceTimeBy(45_000)
        assertTrue(gains.last() < 1f)
        timer.stop()

        assertEquals(1f, gains.last())
        advanceUntilIdle()
        verify(exactly = 0) { player.pause() }
    }

    @Test
    fun `without the option the volume is never touched`() = runTest {
        val gains = mutableListOf<Float>()
        val timer = AdvancedSleepTimer(this, player, fadeEnabled = { false }, onFade = gains::add)

        timer.start(1)
        advanceTimeBy(60_000)
        runCurrent()

        assertTrue(gains.isEmpty())
        verify(exactly = 1) { player.pause() }
    }
}
