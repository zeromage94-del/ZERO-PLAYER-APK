package re.muwmix.yuma.playback.queue

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import re.muwmix.yuma.playback.queues.EmptyQueue

class QueueSaveFingerprintTest {
    private fun snapshot(
        ids: List<String> = listOf("a", "b", "c"),
        index: Int = 1,
        position: Long = 42_000L,
        playWhenReady: Boolean = false,
    ) = QueueSaveSnapshot(
        currentQueue = EmptyQueue,
        queueTitle = "Mix",
        mediaItems = ids.map { MediaItem.Builder().setMediaId(it).build() },
        currentMediaItemIndex = index,
        currentPosition = position,
        playWhenReady = playWhenReady,
        repeatMode = Player.REPEAT_MODE_OFF,
        shuffleModeEnabled = false,
        volume = 1f,
        playbackState = Player.STATE_READY,
    )

    @Test
    fun idlePlayerProducesTheSameFingerprint() {
        assertEquals(snapshot().persistFingerprint(), snapshot().persistFingerprint())
    }

    @Test
    fun anyRealChangeChangesTheFingerprint() {
        val base = snapshot().persistFingerprint()
        assertNotEquals(base, snapshot(position = 43_000L).persistFingerprint())
        assertNotEquals(base, snapshot(index = 2).persistFingerprint())
        assertNotEquals(base, snapshot(ids = listOf("a", "c", "b")).persistFingerprint())
        assertNotEquals(base, snapshot(ids = listOf("a", "b")).persistFingerprint())
        assertNotEquals(base, snapshot(playWhenReady = true).persistFingerprint())
    }

    @Test
    fun queueFingerprintIgnoresWhatGoesInThePlayerStateFile() {
        val base = snapshot().queueFingerprint()
        assertEquals(base, snapshot(position = 43_000L, playWhenReady = true).queueFingerprint())
        assertNotEquals(base, snapshot(index = 2).queueFingerprint())
        assertNotEquals(base, snapshot(ids = listOf("a", "c", "b")).queueFingerprint())
    }
}
