/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.AlbumEntity
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.ui.screens.library.LibraryEntry
import java.time.LocalDateTime

class LibrarySearchTest {
    private val strokes = ArtistEntity(id = "a1", name = "The Strokes")

    private fun song(id: String, title: String, artist: ArtistEntity = strokes, album: String? = null) =
        Song(song = SongEntity(id = id, title = title, albumName = album), artists = listOf(artist))

    private fun album(id: String, title: String, artist: ArtistEntity = strokes) =
        LibraryEntry.SavedAlbum(
            Album(AlbumEntity(id = id, title = title, songCount = 9, duration = 100), artists = listOf(artist)),
        )

    private val songs =
        listOf(
            song("reptilia", "Reptilia", album = "Room on Fire"),
            song("is-this-it", "Is This It", album = "Is This It"),
            song("cafe", "Café da Manhã", ArtistEntity(id = "a2", name = "Luísa Sonza")),
            song("blocked", "Is This Blocked", ArtistEntity(id = "a3", name = "Outro", blockedAt = LocalDateTime.MIN)),
        )
    private val entries =
        listOf(
            LibraryEntry.AppPlaylist(Playlist(PlaylistEntity(id = "p", name = "Só Strokes"), songCount = 3, songThumbnails = emptyList())),
            album("is-this-it", "Is This It"),
            LibraryEntry.FollowedArtist(Artist(strokes, songCount = 2)),
        )

    private fun keys(query: String) = searchLibrary(query, entries, songs).map { it.key }

    @Test
    fun `accents and capital letters do not matter`() {
        assertEquals(listOf("song:cafe"), keys("CAFE da manha"))
        assertEquals(listOf("song:cafe"), keys("luisa"))
    }

    @Test
    fun `words can be spread over title and artist`() {
        assertEquals(listOf("song:reptilia"), keys("strokes reptilia"))
    }

    @Test
    fun `title matches come before playlists, albums and artists, and those before other songs`() {
        assertEquals(listOf("song:is-this-it", "album:is-this-it"), keys("is this it"))
        assertEquals(
            listOf("playlist:p", "album:is-this-it", "artist:a1", "song:is-this-it", "song:reptilia"),
            keys("strokes"),
        )
    }

    @Test
    fun `a blank search finds nothing`() {
        assertTrue(keys("   ").isEmpty())
    }

    @Test
    fun `the preview keeps room for albums when many songs match`() {
        val hits =
            searchLibrary("song", listOf(album("x", "Song Book"), album("y", "Songs"), album("z", "Song")), (1..9).map { song("$it", "Song $it") })

        val preview = hits.preview(5)

        assertEquals(5, preview.size)
        assertEquals(3, preview.count { it is LibraryHit.Track })
        assertEquals(hits.take(3), hits.take(3).preview(5))
    }

    @Test
    fun `account playlists hide when Spotify is off`() {
        val hits = searchLibrary("carro", listOf(LibraryEntry.AccountPlaylist(SpotifyPlaylist(id = "s", name = "Carro"))), emptyList())

        assertEquals(1, hits.visibleHits(isSpotifyActive = true).size)
        assertTrue(hits.visibleHits(isSpotifyActive = false).isEmpty())
    }
}
