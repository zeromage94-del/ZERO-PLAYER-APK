/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.net.ConnectivityManager
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.innertube.models.YouTubeClient
import re.muwmix.yuma.lrclib.models.Track
import re.muwmix.yuma.ui.player.player_0.computeCompactedControlsLayout
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.resolver.PlaybackClientSelector
import re.muwmix.yuma.utils.resolver.fetcher.PlaybackFallbackLadderResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LogAnalysisFixesTest {
    @Test
    fun `lrclib track deserializes when duration is null`() {
        val json = Json { ignoreUnknownKeys = true }
        val payload =
            """
            [
              {
                "id": 1,
                "trackName": "Heaven Knows I'm Miserable Now",
                "artistName": "The Smiths",
                "duration": null,
                "plainLyrics": "I was looking for a job",
                "syncedLyrics": null
              },
              {
                "id": 2,
                "trackName": "Heaven Knows I'm Miserable Now",
                "artistName": "The Smiths",
                "duration": 215.0,
                "plainLyrics": "I was looking for a job",
                "syncedLyrics": "[00:10.00] I was looking for a job"
              }
            ]
            """.trimIndent()

        val tracks = json.decodeFromString<List<Track>>(payload)
        assertEquals(2, tracks.size)
        assertNull(tracks[0].duration)
        assertEquals(215.0, tracks[1].duration)
    }

    @Test
    fun `fallback ladder refuses spotify placeholder immediately`() {
        assertThrows(YTPlayerUtils.BadStreamPlayerResponseException::class.java) {
            runBlocking {
                PlaybackFallbackLadderResolver.resolve(
                    videoId = "spotify:2JiDi0qAXsPwhPqA2qaKGt",
                    playlistId = null,
                    audioQuality = AudioQuality.AUTO,
                    connectivityManager = mockk<ConnectivityManager>(relaxed = true),
                    preferredStreamClient = PlayerStreamClient.ANDROID_VR,
                    networkMetered = false,
                    pinnedFormat = null,
                )
            }
        }
    }

    @Test
    fun `healthy youtube fallback clients come before broken ones`() {
        val clients = PlaybackClientSelector.STREAM_FALLBACK_CLIENTS.toList()
        val healthy = listOf(
            YouTubeClient.VISIONOS,
            YouTubeClient.ANDROID_VR_NO_AUTH,
            YouTubeClient.MOBILE,
            YouTubeClient.IOS,
            YouTubeClient.IPADOS,
            YouTubeClient.WEB_REMIX,
            YouTubeClient.ANDROID_MUSIC,
            YouTubeClient.TVHTML5,
        )
        val demoted = listOf(
            YouTubeClient.ANDROID_VR_1_61_48,
            YouTubeClient.ANDROID_VR_1_43_32,
            YouTubeClient.ANDROID_CREATOR,
            YouTubeClient.ANDROID_TESTSUITE,
            YouTubeClient.TVHTML5_SIMPLY_EMBEDDED_PLAYER,
        )
        val maxHealthyIndex = healthy.maxOf { clients.indexOf(it) }
        val minDemotedIndex = demoted.minOf { clients.indexOf(it) }
        assertTrue(
            "expected healthy clients (maxIdx=$maxHealthyIndex) before demoted clients (minIdx=$minDemotedIndex)",
            maxHealthyIndex < minDemotedIndex,
        )
    }

    @Test
    fun `anonymous metadata client avoids repeating visionOS after fast path`() {
        val anonymous = re.muwmix.yuma.innertube.network.PlaybackAuthState.EMPTY
        assertEquals(YouTubeClient.ANDROID_VR_NO_AUTH, PlaybackClientSelector.resolveMetadataClient(anonymous))
    }

    @Test
    fun `compacted controls layout rejects stale portrait coordinates on smaller height`() {
        // Exato caso do log: H=1440 com M0=1962 e B0=2764 vindos de layout anterior.
        val layout = computeCompactedControlsLayout(
            rootHeight = 1440f,
            capsuleHeaderHeight = 413f,
            toolbarBottom = 337f,
            m0 = 1962f,
            b0 = 2764f,
            transportLift = 37.5f,
            gapG = 60f,
        )
        assertFalse(layout.isReady)
        assertEquals(0f, layout.deficit, 0.001f)
    }
}
