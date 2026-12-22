package re.muwmix.yuma.spotify.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyArtistOverviewTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `related artists and albums come from one answer`() {
        val overview =
            SpotifyArtistApi.parseOverview(
                "a1",
                json(
                    """{"data":{"artistUnion":{"profile":{"name":"Artist"},
                    "relatedContent":{"relatedArtists":{"items":[{"uri":"spotify:artist:r1","profile":{"name":"Related"}},{"uri":"spotify:artist:r2"}]}},
                    "discography":{"albums":{"items":[
                      {"releases":{"items":[{"uri":"spotify:album:x","name":"New","type":"ALBUM","date":{"isoString":"2026-12-01T00:00:00Z","year":2026}}]}},
                      {"releases":{"items":[{"uri":"spotify:album:y","name":"Old","date":{"year":1999}}]}}]}}}}}""",
                ),
            )!!
        assertEquals("Artist", overview.artist.name)
        assertEquals(listOf("r1"), overview.relatedArtists.map { it.id })
        assertEquals(listOf("x" to "2026-12-01T00:00:00Z", "y" to "1999"), overview.albums.map { it.id to it.releaseDate })
    }

    @Test
    fun `the latest release and the singles count, with the date in parts`() {
        val overview =
            SpotifyArtistApi.parseOverview(
                "a1",
                json(
                    """{"data":{"artistUnion":{"profile":{"name":"Artist"},"discography":{
                    "latest":{"uri":"spotify:album:s","name":"Single","date":{"day":5,"month":12,"precision":"DAY","year":2026}},
                    "albums":{"items":[{"releases":{"items":[{"uri":"spotify:album:y","name":"Old","date":{"year":1999,"precision":"YEAR"}}]}}]},
                    "singles":{"items":[
                      {"releases":{"items":[{"uri":"spotify:album:s","name":"Single","date":{"day":5,"month":12,"year":2026}}]}},
                      {"releases":{"items":[{"uri":"spotify:album:t","name":"Other","date":{"day":30,"month":11,"year":2026}}]}}]}}}}}""",
                ),
            )!!
        assertEquals(
            listOf("s" to "2026-12-05", "y" to "1999", "t" to "2026-11-30"),
            overview.albums.map { it.id to it.releaseDate },
        )
        assertEquals(listOf("Artist"), overview.albums.flatMap { it.artists }.map { it.name }.distinct())
    }

    @Test
    fun `an answer without the artist is no overview`() {
        assertNull(SpotifyArtistApi.parseOverview("a1", json("""{"data":{}}""")))
    }
}
