/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.constants.LibraryFilter
import re.muwmix.yuma.constants.SongSortType
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.AlbumEntity
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import java.time.LocalDateTime

class LibraryEntriesTest {
    private val day = LocalDateTime.of(2026, 12, 1, 12, 0)

    private val playlist =
        LibraryEntry.AppPlaylist(
            Playlist(PlaylistEntity(id = "x", name = "Viagem", createdAt = day), songCount = 3, songThumbnails = emptyList()),
        )
    private val album =
        LibraryEntry.SavedAlbum(
            Album(AlbumEntity(id = "x", title = "Átomo", songCount = 9, duration = 100, bookmarkedAt = day.plusDays(2))),
        )
    private val artist =
        LibraryEntry.FollowedArtist(
            Artist(ArtistEntity(id = "x", name = "beta", bookmarkedAt = day.plusDays(1)), songCount = 1),
        )
    private val spotifyFirst = LibraryEntry.AccountPlaylist(SpotifyPlaylist(id = "s1", name = "Zumbido"))
    private val spotifySecond = LibraryEntry.AccountPlaylist(SpotifyPlaylist(id = "s2", name = "Carro"))
    private val all = listOf(playlist, spotifyFirst, spotifySecond, album, artist)

    @Test
    fun `newest first mixes every kind and leaves what has no date at the end`() {
        assertEquals(
            listOf(album, artist, playlist, spotifyFirst, spotifySecond),
            orderedLibrary(all, LibraryOrder.NEWEST),
        )
    }

    @Test
    fun `oldest first also leaves what has no date at the end`() {
        assertEquals(
            listOf(playlist, artist, album, spotifyFirst, spotifySecond),
            orderedLibrary(all, LibraryOrder.OLDEST),
        )
    }

    @Test
    fun `name order ignores case and accents`() {
        val byName = listOf(album, artist, spotifySecond, playlist, spotifyFirst)
        assertEquals(byName, orderedLibrary(all, LibraryOrder.NAME))
        assertEquals(byName.reversed(), orderedLibrary(all, LibraryOrder.NAME_DESCENDING))
    }

    @Test
    fun `the search keeps only the names that match`() {
        assertEquals(listOf(spotifySecond), orderedLibrary(all, LibraryOrder.NEWEST, query = " car "))
        assertTrue(orderedLibrary(all, LibraryOrder.NEWEST, query = "nada").isEmpty())
    }

    @Test
    fun `the same id in different kinds does not repeat a key`() {
        assertEquals(all.size, all.map { it.key }.toSet().size)
    }

    private fun song(
        id: String,
        title: String,
        artistName: String = "Alguém",
        album: String? = null,
        inLibrary: LocalDateTime? = null,
        liked: LocalDateTime? = null,
        downloaded: LocalDateTime? = null,
        playTime: Long = 0,
        blockedAt: LocalDateTime? = null,
    ) = Song(
        song =
            SongEntity(
                id = id,
                title = title,
                albumName = album,
                inLibrary = inLibrary,
                liked = liked != null,
                likedDate = liked,
                dateDownload = downloaded,
                totalPlayTime = playTime,
            ),
        artists = listOf(ArtistEntity(id = "a-$artistName", name = artistName, blockedAt = blockedAt)),
    )

    private val songs =
        listOf(
            song("1", "Mar", artistName = "Zeca", liked = day.plusDays(5), downloaded = day, playTime = 5),
            song("2", "água", artistName = "Ana", album = "Marés", inLibrary = day.plusDays(1), playTime = 50),
            song("3", "Rio", artistName = "Maria", downloaded = day.plusDays(2), playTime = 1),
            song("4", "Mar bloqueado", blockedAt = day, inLibrary = day),
        )

    private fun ids(sortType: SongSortType, isDescending: Boolean, query: String = "") =
        orderedLibrarySongs(songs, sortType, isDescending, query).map { it.id }

    @Test
    fun `songs of blocked artists stay out`() {
        assertEquals(listOf("2", "1", "3"), ids(SongSortType.NAME, isDescending = false))
    }

    @Test
    fun `a download date alone does not put a song in the library`() {
        val kept = songs.filter { it.belongsToLibrary(downloadedIds = emptySet()) }.map { it.id }

        assertEquals(listOf("1", "2", "4"), kept)
        assertEquals(songs, songs.filter { it.belongsToLibrary(downloadedIds = setOf("3")) })
    }

    @Test
    fun `a downloaded song and its own file show up once`() {
        fun track(id: String, title: String, duration: Int, isLocal: Boolean) =
            Song(
                song = SongEntity(id = id, title = title, duration = duration, isLocal = isLocal),
                artists = listOf(ArtistEntity(id = "a", name = "The Strokes")),
            )
        val library =
            listOf(
                track("content://1", "Razorblade", duration = 208, isLocal = true),
                track("spotify:1", "Razorblade", duration = 208, isLocal = false),
                track("content://2", "Razorblade", duration = 420, isLocal = true),
                track("content://3", "Only a file", duration = 100, isLocal = true),
            )

        assertEquals(listOf("spotify:1", "content://2", "content://3"), library.withoutFileCopies().map { it.id })
    }

    @Test
    fun `date added uses the first time the song entered the library`() {
        assertEquals(listOf("3", "2", "1"), ids(SongSortType.CREATE_DATE, isDescending = true))
    }

    @Test
    fun `songs can be ordered by artist and by time listened`() {
        assertEquals(listOf("2", "3", "1"), ids(SongSortType.ARTIST, isDescending = false))
        assertEquals(listOf("2", "1", "3"), ids(SongSortType.PLAY_TIME, isDescending = true))
    }

    @Test
    fun `the song search looks at title, artist and album`() {
        assertEquals(listOf("2", "1", "3"), ids(SongSortType.NAME, isDescending = false, query = "mar"))
        assertEquals(listOf("1"), ids(SongSortType.NAME, isDescending = false, query = "zeca"))
    }

    @Test
    fun `every default filter of the settings opens a page`() {
        assertEquals(LibraryPage.ALL, LibraryFilter.LIBRARY.toPage())
        assertEquals(LibraryPage.PLAYLISTS, LibraryFilter.SPOTIFY.toPage())
        assertEquals(LibraryPage.SONGS, LibraryFilter.SONGS.toPage())
    }
}
