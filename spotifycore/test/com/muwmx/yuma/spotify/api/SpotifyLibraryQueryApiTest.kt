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

class SpotifyLibraryQueryApiTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun trackJoinsFirstAndOtherArtists() {
        val track =
            SpotifyLibraryQueryApi.parseTrackUnion(
                json(
                    """
                    {"data":{"trackUnion":{"__typename":"Track","name":"Song","uri":"spotify:track:abc",
                      "duration":{"totalMilliseconds":222200},"contentRating":{"label":"NONE"},
                      "albumOfTrack":{"name":"Album","uri":"spotify:album:xyz",
                        "coverArt":{"sources":[{"url":"https://i.scdn.co/image/1","width":300,"height":300}]}},
                      "firstArtist":{"items":[{"uri":"spotify:artist:1","profile":{"name":"First"}}]},
                      "otherArtists":{"items":[{"uri":"spotify:artist:2","profile":{"name":"Second"}}]}}}}
                    """,
                ),
            )

        assertEquals("abc", track.id)
        assertEquals("Song", track.name)
        assertEquals(222_200, track.durationMs)
        assertEquals(listOf("First", "Second"), track.artists.map { it.name })
        assertEquals("Album", track.album?.name)
    }

    @Test
    fun missingTrackIsAnError() {
        assertThrows(Spotify.SpotifyException::class.java) {
            SpotifyLibraryQueryApi.parseTrackUnion(json("""{"data":{"trackUnion":{"__typename":"NotFound"}}}"""))
        }
    }

    @Test
    fun topContentReadsTracksAndArtistsAndSkipsUnavailableItems() {
        val response =
            json(
                """
                {"data":{"me":{"profile":{
                  "topArtists":{"__typename":"ArtistPageV2","totalCount":7,"items":[
                    {"data":{"__typename":"Artist","uri":"spotify:artist:1","profile":{"name":"Artist"},
                      "visuals":{"avatarImage":{"sources":[{"url":"https://i.scdn.co/image/2"}]}}}},
                    {"data":{"__typename":"GenericError"}}]},
                  "topTracks":{"__typename":"TrackPageV2","totalCount":9,"items":[
                    {"data":{"__typename":"Track","name":"Song","uri":"spotify:track:abc",
                      "artists":{"items":[{"uri":"spotify:artist:1","profile":{"name":"Artist"}}]}}},
                    {"data":{"__typename":"NotFound"}}]}}}}}
                """,
            )

        val artists = SpotifyLibraryQueryApi.parseTopArtists(response, limit = 20, offset = 0)
        assertEquals(listOf("1" to "Artist"), artists.items.map { it.id to it.name })
        assertEquals("https://i.scdn.co/image/2", artists.items.single().images.first().url)
        assertEquals(7, artists.total)

        val tracks = SpotifyLibraryQueryApi.parseTopTracks(response, limit = 20, offset = 0)
        assertEquals(listOf("abc" to "Song"), tracks.items.map { it.id to it.name })
        assertEquals(9, tracks.total)
    }

    @Test
    fun likedPageCountsTheItemsItCouldNotRead() {
        val page =
            SpotifyLibraryQueryApi.parseLikedSongs(
                json(
                    """
                    {"data":{"me":{"library":{"tracks":{"totalCount":60,"items":[
                      {"track":{"_uri":"spotify:track:a","data":{"__typename":"Track","name":"Song"}}},
                      {"track":{"_uri":"spotify:track:b","data":{"__typename":"NotFound"}}},
                      {"track":null}]}}}}}
                    """,
                ),
                limit = 50,
                offset = 0,
            )

        assertEquals(listOf("a"), page.items.map { it.track.id })
        assertEquals(3, page.rawItemCount)
        assertEquals(60, page.total)
    }

    @Test
    fun emptyLikedListIsReadAsEmpty() {
        val page =
            SpotifyLibraryQueryApi.parseLikedSongs(
                json("""{"data":{"me":{"library":{"tracks":{"totalCount":0,"items":[]}}}}}"""),
                limit = 50,
                offset = 0,
            )

        assertEquals(0, page.rawItemCount)
        assertEquals(0, page.total)
    }

    /** Taken for an empty list, it would make the sync remove every like. */
    @Test
    fun likedAnswerWithoutItemsAndTotalIsAnError() {
        assertThrows(Spotify.SpotifyException::class.java) {
            SpotifyLibraryQueryApi.parseLikedSongs(
                json("""{"data":{"me":{"library":{"tracks":{"__typename":"GenericError"}}}}}"""),
                limit = 50,
                offset = 0,
            )
        }
    }
}
