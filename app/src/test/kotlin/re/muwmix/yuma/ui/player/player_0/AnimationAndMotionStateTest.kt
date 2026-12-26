/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.download.DownloadFallbackPolicy
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.PlaylistDeltaCalculator
import re.muwmix.yuma.download.mergeIndexSnapshot
import re.muwmix.yuma.ui.component.splash.dispatchImmediateSplashCompletion
import re.muwmix.yuma.ui.component.splash.shouldSkipSplashImmediately

class AnimationAndMotionStateTest {
    @Test
    fun shouldSnapImmersiveCoverTransitionSnapsOnImmersiveLyricsExit() {
        assertTrue(
            shouldSnapImmersiveCoverTransition(
                isImmersiveEnabled = true,
                animationsDisabled = false,
                wasOverlayVisible = true,
                isOverlayVisible = false,
                isLyricsVisible = false,
            ),
        )
    }

    @Test
    fun shouldSnapImmersiveCoverTransitionSnapsWhenAnimationsDisabled() {
        assertTrue(
            shouldSnapImmersiveCoverTransition(
                isImmersiveEnabled = false,
                animationsDisabled = true,
                wasOverlayVisible = false,
                isOverlayVisible = true,
                isLyricsVisible = true,
            ),
        )
    }

    @Test
    fun shouldSnapImmersiveCoverTransitionAnimatesDuringNormalStates() {
        // Entrando na letra ou sem modo imersivo: não faz snap.
        assertFalse(
            shouldSnapImmersiveCoverTransition(
                isImmersiveEnabled = true,
                animationsDisabled = false,
                wasOverlayVisible = false,
                isOverlayVisible = true,
                isLyricsVisible = true,
            ),
        )
        assertFalse(
            shouldSnapImmersiveCoverTransition(
                isImmersiveEnabled = false,
                animationsDisabled = false,
                wasOverlayVisible = true,
                isOverlayVisible = false,
                isLyricsVisible = false,
            ),
        )
        // Ainda dentro da letra (overlay visível): não faz snap prematuro.
        assertFalse(
            shouldSnapImmersiveCoverTransition(
                isImmersiveEnabled = true,
                animationsDisabled = false,
                wasOverlayVisible = true,
                isOverlayVisible = true,
                isLyricsVisible = false,
            ),
        )
    }

    @Test
    fun splashOverlayImmediateSkipInvokesAllCallbacksInOrder() {
        assertTrue(shouldSkipSplashImmediately(splashOverlayEnabled = true, animationsDisabled = true))
        assertTrue(shouldSkipSplashImmediately(splashOverlayEnabled = false, animationsDisabled = false))
        assertFalse(shouldSkipSplashImmediately(splashOverlayEnabled = true, animationsDisabled = false))

        val events = mutableListOf<String>()
        dispatchImmediateSplashCompletion(
            onPrewarmStart = { events += "prewarm" },
            onBurstStart = { events += "burst" },
            onDismiss = { events += "dismiss" },
        )
        assertEquals(listOf("prewarm", "burst", "dismiss"), events)
    }

    @Test
    fun mergeIndexSnapshotDropsRemovedAndPrefersLiveUpdates() {
        val merged =
            mergeIndexSnapshot(
                index = mapOf("a" to "old_a", "b" to "old_b", "c" to "old_c"),
                live = mapOf("b" to "new_b", "d" to "new_d"),
                removed = setOf("a"),
            )
        assertEquals(mapOf("b" to "new_b", "c" to "old_c", "d" to "new_d"), merged)
    }

    @Test
    fun playlistDeltaCalculatorComputesDistinctTracksAndSpotifyAliases() {
        val delta =
            PlaylistDeltaCalculator.compute(
                trackIds = listOf("t1", "t2", "t2", "", "t3"),
                downloadedIds = setOf("t1", "t3"),
            )
        assertEquals(3, delta.totalCount)
        assertEquals(2, delta.downloadedCount)
        assertEquals(1, delta.missingCount)
        assertTrue(delta.hasNewTracksToSync)

        val aliasDelta =
            PlaylistDeltaCalculator.computeWithAliases(
                trackIdGroups =
                    listOf(
                        listOf("spotify:1", "yt_1"),
                        listOf("spotify:2", "yt_2"),
                        listOf("spotify:1", "yt_1"),
                    ),
                downloadedIds = setOf("yt_1"),
            )
        assertEquals(2, aliasDelta.totalCount)
        assertEquals(1, aliasDelta.downloadedCount)
        assertEquals(1, aliasDelta.missingCount)
    }

    @Test
    fun downloadFallbackPolicyBlocksLoopAndLocalDiskErrors() {
        assertFalse(
            DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(
                reason = FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE,
                allowFallback = false,
            ),
        )
        assertFalse(
            DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(
                reason = FlacDownloader.FlacFailureReason.STORAGE_FULL,
                allowFallback = true,
            ),
        )
        assertTrue(
            DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(
                reason = FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE,
                allowFallback = true,
            ),
        )
    }
}
