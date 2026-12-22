package re.muwmix.yuma.playback

import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import re.muwmix.yuma.playback.service.MusicServiceLifecycle

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetActionTest {
    private val delegate = mockk<MusicServiceLifecycle.Delegate>(relaxed = true)

    private fun TestScope.lifecycleWith(player: Player): MusicServiceLifecycle {
        every { delegate.player } returns player
        every { delegate.queueRestoreCompleted } returns MutableStateFlow(true)
        every { delegate.startForegroundPlaybackService() } returns true
        return MusicServiceLifecycle(backgroundScope, backgroundScope, delegate)
    }

    private fun MusicServiceLifecycle.tapPlayPause() {
        val intent = mockk<Intent> { every { action } returns "re.muwmix.yuma.WIDGET_PLAY_PAUSE" }
        onStartCommand(intent, 0, 1) {}
    }

    @Test
    fun `every tap goes back to the foreground`() =
        runTest {
            val player =
                mockk<Player>(relaxed = true) {
                    every { mediaItemCount } returns 3
                    every { currentMediaItem } returns MediaItem.EMPTY
                    every { playbackState } returns Player.STATE_READY
                }
            val lifecycle = lifecycleWith(player)

            lifecycle.tapPlayPause()
            lifecycle.tapPlayPause()

            verify(exactly = 2) { delegate.startForegroundPlaybackService() }
            verify(exactly = 0) { delegate.stopForegroundService() }
        }

    @Test
    fun `play at the end of the queue starts again`() =
        runTest {
            var state = Player.STATE_ENDED
            val player =
                mockk<Player>(relaxed = true) {
                    every { mediaItemCount } returns 3
                    every { currentMediaItem } returns MediaItem.EMPTY
                    every { playbackState } answers { state }
                    every { playWhenReady } returns true
                    every { seekToDefaultPosition() } answers { state = Player.STATE_BUFFERING }
                }

            lifecycleWith(player).tapPlayPause()

            verify(exactly = 1) { player.playWhenReady = true }
            verify(exactly = 0) { delegate.stopForegroundService() }
        }

    @Test
    fun `an empty queue does not leave the notification behind`() =
        runTest {
            val player =
                mockk<Player>(relaxed = true) {
                    every { mediaItemCount } returns 0
                    every { currentMediaItem } returns null
                    every { playbackState } returns Player.STATE_IDLE
                }

            lifecycleWith(player).tapPlayPause()

            verify(exactly = 1) { delegate.stopForegroundService() }
        }
}
