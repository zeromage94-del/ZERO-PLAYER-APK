/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback

import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import re.muwmix.yuma.car.CarConnectionReceiver
import re.muwmix.yuma.playback.service.MusicServiceLifecycle

@OptIn(ExperimentalCoroutinesApi::class)
class CarAutoplayTest {
    private val queueRestored = MutableStateFlow(false)
    private var isCarReady = false
    private val player =
        mockk<Player>(relaxed = true) {
            every { mediaItemCount } returns 3
            every { currentMediaItem } returns MediaItem.EMPTY
            every { playbackState } returns Player.STATE_READY
            every { playWhenReady } returns false
        }

    private fun TestScope.connectCar() {
        val store = mockk<DataStore<Preferences>> { every { data } returns MutableStateFlow(emptyPreferences()) }
        val delegate =
            mockk<MusicServiceLifecycle.Delegate>(relaxed = true) {
                every { dataStore } returns store
                every { this@mockk.player } returns this@CarAutoplayTest.player
                every { queueRestoreCompleted } returns queueRestored
                every { isCarAudioReady() } answers { isCarReady }
            }
        val intent = mockk<Intent> { every { action } returns CarConnectionReceiver.ACTION_CAR_CONNECTED }
        MusicServiceLifecycle(backgroundScope, backgroundScope, delegate).onStartCommand(intent, 0, 1) {}
        verify(exactly = 1) { delegate.startForegroundPlaybackService() }
    }

    @Test
    fun `plays only after the queue is back and the sound is in the car`() =
        runTest {
            connectCar()
            advanceTimeBy(5_000)
            verify(exactly = 0) { player.play() }

            queueRestored.value = true
            advanceTimeBy(5_000)
            verify(exactly = 0) { player.play() }

            isCarReady = true
            advanceTimeBy(3_000)
            runCurrent()
            verify(exactly = 1) { player.play() }
        }

    @Test
    fun `never plays on the phone speaker when the car does not take the sound`() =
        runTest {
            queueRestored.value = true
            connectCar()
            advanceTimeBy(60_000)
            isCarReady = true
            advanceTimeBy(10_000)
            verify(exactly = 0) { player.play() }
        }
}
