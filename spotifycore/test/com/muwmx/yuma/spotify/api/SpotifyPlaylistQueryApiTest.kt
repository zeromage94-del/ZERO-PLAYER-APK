/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import re.muwmix.yuma.spotify.Spotify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SpotifyPlaylistQueryApiTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun playlistPageCountsTheItemsItCouldNotRead() {
        val page =
            SpotifyPlaylistQueryApi.parseMyPlaylists(
                json(
                    """
                    {"data":{"me":{"libraryV3":{"__typename":"LibraryPage","totalCount":60,"items":[
                      {"item":{"__typename":"PlaylistResponseWrapper","_uri":"spotify:playlist:p1",
                        "data":{"__typename":"Playlist","name":"Mix"}}},
                      {"item":{"__typename":"PlaylistResponseWrapper","_uri":"spotify:playlist:p2",
                        "data":{"__typename":"NotFound"}}},
                      {"item":{"__typename":"PseudoPlaylistResponseWrapper","_uri":"spotify:collection:tracks"}}]}}}}
                    """,
                ),
                limit = 50,
                offset = 0,
            )

        assertEquals(listOf("p1"), page.items.map { it.id })
        assertEquals(3, page.rawItemCount)
        assertEquals(60, page.total)
    }

    /** Taken for an empty library, it would make the sync remove every Spotify playlist. */
    @Test
    fun playlistAnswerWithoutItemsAndTotalIsAnError() {
        assertThrows(Spotify.SpotifyException::class.java) {
            SpotifyPlaylistQueryApi.parseMyPlaylists(
                json("""{"data":{"me":{"libraryV3":{"__typename":"GenericError"}}}}"""),
                limit = 50,
                offset = 0,
            )
        }
    }
}
