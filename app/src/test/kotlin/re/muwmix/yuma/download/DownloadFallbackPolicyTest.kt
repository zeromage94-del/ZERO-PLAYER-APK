/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import re.muwmix.yuma.constants.FlacQuality
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFallbackPolicyTest {
    @After
    fun tearDown() {
        DownloadFallbackGuard.resetForTest()
    }

    @Test
    fun `qobuz falls back to youtube on source and stream failures when allowed`() {
        val eligible = listOf(
            FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE,
            FlacDownloader.FlacFailureReason.NETWORK_ERROR,
            FlacDownloader.FlacFailureReason.TIMEOUT,
            FlacDownloader.FlacFailureReason.INVALID_FORMAT,
            FlacDownloader.FlacFailureReason.CORRUPT_FILE,
        )
        for (reason in eligible) {
            assertTrue("expected fallback for $reason", DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(reason, allowFallback = true))
            assertFalse("disabled fallback should block $reason", DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(reason, allowFallback = false))
        }
    }

    @Test
    fun `qobuz does not fall back on local storage or input errors`() {
        val ineligible = listOf(
            FlacDownloader.FlacFailureReason.MISSING_INPUT,
            FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE,
            FlacDownloader.FlacFailureReason.WRITE_ERROR,
            FlacDownloader.FlacFailureReason.STORAGE_FULL,
            FlacDownloader.FlacFailureReason.UNKNOWN,
        )
        for (reason in ineligible) {
            assertFalse("expected no fallback for $reason", DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(reason, allowFallback = true))
        }
    }

    @Test
    fun `youtube falls back to qobuz on source restrictions when qobuz is enabled`() {
        val eligible = listOf(
            DownloadFailureReason.LOGIN_REQUIRED,
            DownloadFailureReason.ACCESS_DENIED,
            DownloadFailureReason.STREAM_FAILED,
            DownloadFailureReason.TIMED_OUT,
            DownloadFailureReason.RATE_LIMITED,
            DownloadFailureReason.MATCH_FAILED,
        )
        for (reason in eligible) {
            assertTrue(
                "expected fallback for $reason",
                DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(reason, allowFallback = true, qobuzEnabled = true),
            )
            assertFalse(
                "qobuz disabled should block $reason",
                DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(reason, allowFallback = true, qobuzEnabled = false),
            )
            assertFalse(
                "allowFallback=false should block $reason",
                DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(reason, allowFallback = false, qobuzEnabled = true),
            )
        }
    }

    @Test
    fun `youtube does not fall back to qobuz when offline or storage unavailable`() {
        assertFalse(
            DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(
                DownloadFailureReason.NO_CONNECTION,
                allowFallback = true,
                qobuzEnabled = true,
            ),
        )
        assertFalse(
            DownloadFallbackPolicy.shouldFallbackYouTubeToQobuz(
                DownloadFailureReason.STORAGE_UNAVAILABLE,
                allowFallback = true,
                qobuzEnabled = true,
            ),
        )
    }

    @Test
    fun `direct youtube id check excludes placeholders and local ids`() {
        assertTrue(DownloadFallbackPolicy.isDirectYouTubeId("9ayiYR24hzQ"))
        assertFalse(DownloadFallbackPolicy.isDirectYouTubeId("spotify:2JiDi0qAXsPwhPqA2qaKGt"))
        assertFalse(DownloadFallbackPolicy.isDirectYouTubeId("local_123"))
        assertFalse(DownloadFallbackPolicy.isDirectYouTubeId("sp_abc"))
        assertFalse(DownloadFallbackPolicy.isDirectYouTubeId(""))
    }

    @Test
    fun `fallback guard consumes marker once and respects expiry`() {
        DownloadFallbackGuard.markFallbackToYouTube("abc123", nowMs = 1_000L)
        assertTrue(DownloadFallbackGuard.consumeFallbackFromQobuz("abc123", nowMs = 2_000L))
        // Second call must return false (consumed)
        assertFalse(DownloadFallbackGuard.consumeFallbackFromQobuz("abc123", nowMs = 2_000L))

        // Expired entry returns false
        DownloadFallbackGuard.markFallbackToYouTube("old123", nowMs = 1_000L)
        assertFalse(DownloadFallbackGuard.consumeFallbackFromQobuz("old123", nowMs = 1_000L + 7L * 60L * 60L * 1000L))

        // Clear removes marker
        DownloadFallbackGuard.markFallbackToYouTube("clr123", nowMs = 1_000L)
        DownloadFallbackGuard.clear("clr123")
        assertFalse(DownloadFallbackGuard.consumeFallbackFromQobuz("clr123", nowMs = 2_000L))
    }

    @Test
    fun `fallback badge persists across completion clear and clears on removal`() {
        DownloadFallbackGuard.markFallbackToYouTube("fb_vid_1", nowMs = 1_000L)
        assertTrue(DownloadFallbackGuard.hasFallbackBadge("fb_vid_1"))
        // Ao concluir o download, clear() limpa apenas o anti-loop; o selo da UI permanece.
        DownloadFallbackGuard.clear("fb_vid_1")
        assertTrue(DownloadFallbackGuard.hasFallbackBadge("fb_vid_1"))
        // Ao remover o download, clearBadge() limpa o selo.
        DownloadFallbackGuard.clearBadge("fb_vid_1")
        assertFalse(DownloadFallbackGuard.hasFallbackBadge("fb_vid_1"))
    }

    @Test
    fun `allFallbackBadgeIds tracks active fallback tracks and bumps badgeVersion`() {
        val v0 = DownloadFallbackGuard.badgeVersion.value
        DownloadFallbackGuard.markFallbackToYouTube("fb_1", nowMs = 1_000L)
        DownloadFallbackGuard.markFallbackToYouTube("fb_2", nowMs = 1_000L)
        assertEquals(setOf("fb_1", "fb_2"), DownloadFallbackGuard.allFallbackBadgeIds())
        assertTrue(DownloadFallbackGuard.badgeVersion.value > v0)

        val v1 = DownloadFallbackGuard.badgeVersion.value
        DownloadFallbackGuard.clearBadge("fb_1")
        assertEquals(setOf("fb_2"), DownloadFallbackGuard.allFallbackBadgeIds())
        assertTrue(DownloadFallbackGuard.badgeVersion.value > v1)
    }

    @Test
    fun `playlist size estimate scales with selected FLAC quality`() {
        val cd = PlaylistDownloadProgressCalculator.estimatePlaylistBytes(4, PlaylistDownloadFormat.FLAC, FlacQuality.CD)
        val hiRes = PlaylistDownloadProgressCalculator.estimatePlaylistBytes(4, PlaylistDownloadFormat.FLAC, FlacQuality.HI_RES)
        val max = PlaylistDownloadProgressCalculator.estimatePlaylistBytes(4, PlaylistDownloadFormat.FLAC, FlacQuality.MAX)
        assertEquals(4L * PlaylistDownloadProgressCalculator.ESTIMATED_FLAC_BYTES_PER_TRACK, cd)
        assertEquals(4L * PlaylistDownloadProgressCalculator.ESTIMATED_FLAC_HIRES_BYTES_PER_TRACK, hiRes)
        assertEquals(4L * PlaylistDownloadProgressCalculator.ESTIMATED_FLAC_MAX_BYTES_PER_TRACK, max)
        assertTrue(hiRes > cd * 2)
    }

    @Test
    fun `lossless unavailable tracks persist across ids by track identity and clear on upgrade`() {
        DownloadFallbackGuard.markLosslessUnavailable(
            songId = "spotify:abc",
            title = "Stay with Me - Original Club Mix",
            artist = "DJ Test",
            nowMs = 1_000L,
        )
        assertTrue(
            DownloadFallbackGuard.isLosslessUnavailable(
                songId = "spotify:abc",
                title = null,
                artist = null,
                nowMs = 2_000L,
            ),
        )
        assertTrue(
            DownloadFallbackGuard.isLosslessUnavailable(
                songId = "yt_other_id",
                title = "Stay with Me (Original Club Mix)",
                artist = "DJ Test",
                nowMs = 2_000L,
            ),
        )
        // Expira após 7 dias
        assertFalse(
            DownloadFallbackGuard.isLosslessUnavailable(
                songId = "spotify:abc",
                title = "Stay with Me - Original Club Mix",
                artist = "DJ Test",
                nowMs = 1_000L + 8L * 24L * 60L * 60L * 1000L,
            ),
        )
        // Limpa explicitamente quando o upgrade para FLAC é solicitado ou concluído
        DownloadFallbackGuard.markLosslessUnavailable("spotify:abc", "Stay with Me - Original Club Mix", "DJ Test", nowMs = 1_000L)
        DownloadFallbackGuard.clearLosslessUnavailable("spotify:abc", "Stay with Me - Original Club Mix", "DJ Test")
        assertFalse(DownloadFallbackGuard.isLosslessUnavailable("spotify:abc", "Stay with Me - Original Club Mix", "DJ Test", nowMs = 2_000L))
    }
}
