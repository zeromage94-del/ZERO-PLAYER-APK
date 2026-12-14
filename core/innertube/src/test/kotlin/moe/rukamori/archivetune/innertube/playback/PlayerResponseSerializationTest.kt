/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.innertube.playback

import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.response.NextResponse
import moe.rukamori.archivetune.innertube.models.response.PlayerResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerResponseSerializationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Test
    fun `TVHTML5 videoDetails missing title author and viewCount deserializes cleanly`() {
        val payload =
            """
            {
              "responseContext": {},
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "9ayiYR24hzQ",
                "lengthSeconds": "214"
              }
            }
            """.trimIndent()

        val response = json.decodeFromString<PlayerResponse>(payload)
        assertEquals("OK", response.playabilityStatus.status)
        assertNotNull(response.videoDetails)
        assertEquals("9ayiYR24hzQ", response.videoDetails?.videoId)
        assertEquals("", response.videoDetails?.title)
        assertEquals("", response.videoDetails?.author)
        assertEquals("0", response.videoDetails?.viewCount)
        assertEquals("214", response.videoDetails?.lengthSeconds)
    }

    @Test
    fun `watch next without playlistPanelRenderer still returns lyricsEndpoint without NPE`() {
        val payload =
            """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [
                        { "tabRenderer": { "title": "Up next" } },
                        {
                          "tabRenderer": {
                            "title": "Lyrics",
                            "endpoint": {
                              "browseEndpoint": { "browseId": "MPLYt_abc123" }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent()
        val response = json.decodeFromString<NextResponse>(payload)
        val (result, automix) = PlayerWatchNextOps.parseNextResponse(response, WatchEndpoint(videoId = "abc123"))
        assertNull(automix)
        assertEquals("MPLYt_abc123", result.lyricsEndpoint?.browseId)
        assertTrue(result.items.isEmpty())
        assertNull(result.continuation)
    }
}
