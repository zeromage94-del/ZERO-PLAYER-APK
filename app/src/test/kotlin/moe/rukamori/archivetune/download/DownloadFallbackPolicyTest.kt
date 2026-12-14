/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import org.junit.After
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
}
