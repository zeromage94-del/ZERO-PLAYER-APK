/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStreamRecoveryTrackerTest {
    private val tracker = PlaybackStreamRecoveryTracker()

    @Test
    fun aRefusedStreamIsRetriedThreeTimesAndThenGivesUp() {
        repeat(3) { assertTrue(tracker.registerRefusedStreamRetry("a")) }

        assertFalse(tracker.registerRefusedStreamRetry("a"))
    }

    @Test
    fun otherErrorsAreStillRetriedOnce() {
        assertTrue(tracker.registerRefusedStreamRetry("a"))
        assertTrue(tracker.registerRetryAttempt("a"))

        assertFalse(tracker.registerRetryAttempt("a"))
    }

    @Test
    fun theCountStartsAgainWhenTheSongPlaysOrChanges() {
        repeat(3) { tracker.registerRefusedStreamRetry("a") }
        tracker.onPlaybackRecovered("a")
        repeat(3) { assertTrue(tracker.registerRefusedStreamRetry("a")) }

        tracker.onMediaItemChanged("a")
        assertFalse(tracker.registerRefusedStreamRetry("a"))

        tracker.onMediaItemChanged("b")
        assertTrue(tracker.registerRefusedStreamRetry("a"))
    }
}
