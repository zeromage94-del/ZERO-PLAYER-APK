/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifySearchResult
import re.muwmix.yuma.spotify.models.SpotifyTrack

class SearchSourcesTest {
    private val tracks = (1..20).map { SpotifyTrack(id = "t$it", name = "Track $it") }
    private val result =
        SpotifySearchResult(
            tracks = SpotifyPaging(items = tracks, total = 45),
            albums = SpotifyPaging(items = listOf(SpotifyAlbum(id = "a1"), SpotifyAlbum(id = "a2")), total = 2),
            playlists = SpotifyPaging(items = listOf(SpotifyPlaylist(id = "p1")), total = 1),
        )

    @Test
    fun `each Spotify type pages until its own total`() {
        assertEquals("20", result.pageOf(SpotifySearchType.TRACKS, offset = 0, limit = 20).next)
        assertNull(result.pageOf(SpotifySearchType.TRACKS, offset = 40, limit = 20).next)
        assertNull(result.pageOf(SpotifySearchType.ALBUMS, offset = 0, limit = 20).next)
        assertEquals(SearchPage(emptyList<SpotifyFound>()), result.pageOf(SpotifySearchType.ARTISTS, offset = 0, limit = 20))
    }

    @Test
    fun `the Spotify overview mixes songs, one album and one playlist`() {
        assertEquals(
            listOf("track:t1", "track:t2", "track:t3", "album:a1", "playlist:p1"),
            result.overview(limit = 5).map { it.key },
        )
        assertEquals(
            listOf("track:t1", "track:t2", "track:t3", "track:t4", "track:t5"),
            SpotifySearchResult(tracks = result.tracks).overview(limit = 5).map { it.key },
        )
    }

    @Test
    fun `sorting by views keeps items without views at the end`() {
        val artist = ArtistItem(id = "artist", title = "Artist", thumbnail = null, shuffleEndpoint = null, radioEndpoint = null)
        val few = SongItem(id = "few", title = "Few", artists = emptyList(), thumbnail = "", viewCount = 10)
        val many = SongItem(id = "many", title = "Many", artists = emptyList(), thumbnail = "", viewCount = 900)

        assertEquals(listOf(many, few, artist), listOf(artist, few, many).sortedFor(OnlineSearchSort.VIEWS))
        assertEquals(listOf(artist, few, many), listOf(artist, few, many).sortedFor(OnlineSearchSort.DEFAULT))
    }

    @Test
    fun `a pasted Spotify link opens instead of being searched`() {
        val id = "37i9dQZF1DXcBWIGoYBM5M"

        assertEquals(SearchRequest.OpenLink("spotify_playlist/$id"), searchRequest(" https://open.spotify.com/playlist/$id?si=abc "))
        assertEquals(SearchRequest.OpenLink("spotify_album/$id"), searchRequest("https://open.spotify.com/album/$id"))
        assertEquals(SearchRequest.Find("the strokes"), searchRequest("  the strokes "))
        assertNull(searchRequest("   "))
    }
}
