package re.muwmix.yuma.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifySimpleAlbum
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.scaffold.shouldCollapsePlayerOnEnter
import re.muwmix.yuma.ui.screens.album.spotifyTracksDownloadState
import re.muwmix.yuma.ui.screens.library.PlaylistSourceFilter
import re.muwmix.yuma.ui.screens.library.matchesPlaylistQuery
import re.muwmix.yuma.ui.screens.library.visibleSpotifyLibraryPlaylists
import re.muwmix.yuma.ui.screens.library.copiedSpotifyPlaylistIds
import re.muwmix.yuma.ui.screens.library.withoutSpotifyMirrorsOfCopies
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.ui.utils.HeaderDownloadState

class SpotifyParityTest {
    private fun track(id: String, name: String, artist: String, album: String = "") =
        SpotifyTrack(
            id = id,
            name = name,
            artists = listOf(SpotifySimpleArtist(name = artist)),
            album = SpotifySimpleAlbum(id = "a_$album", name = album),
        )

    // IDs no formato do Spotify (22 caracteres alfanuméricos), para o placeholder `spotify:<id>` existir.
    private val idA = "4uLU6hMCjMI75M1A2tKUQC"
    private val idB = "7ouMYWpwJ422jRcDASZB7P"
    private val idC = "0VjIjW4GlUZAMYd2vXMi3b"

    private val liked =
        listOf(
            track(idA, "beta", "Zed", "Mid"),
            track(idB, "Alpha", "anna", "Zoo"),
            track(idC, "gamma", "Bob", "Abc"),
        )

    @Test
    fun `added order keeps the API order and ascending reverses it`() {
        assertEquals(listOf(idA, idB, idC), sortSpotifyLikedTracks(liked, SpotifyLikedSortType.ADDED, true).map { it.id })
        assertEquals(listOf(idC, idB, idA), sortSpotifyLikedTracks(liked, SpotifyLikedSortType.ADDED, false).map { it.id })
    }

    @Test
    fun `name artist and album sorts ignore case`() {
        assertEquals(listOf(idB, idA, idC), sortSpotifyLikedTracks(liked, SpotifyLikedSortType.NAME, false).map { it.id })
        assertEquals(listOf(idC, idA, idB), sortSpotifyLikedTracks(liked, SpotifyLikedSortType.NAME, true).map { it.id })
        assertEquals(listOf(idB, idC, idA), sortSpotifyLikedTracks(liked, SpotifyLikedSortType.ARTIST, false).map { it.id })
        assertEquals(listOf(idC, idA, idB), sortSpotifyLikedTracks(liked, SpotifyLikedSortType.ALBUM, false).map { it.id })
    }

    @Test
    fun `spotify playlists respect filter query and drop copies already in the app`() {
        val playlists =
            listOf(
                SpotifyPlaylist(id = "p1", name = "Road Trip"),
                SpotifyPlaylist(id = "p2", name = "Focus"),
                SpotifyPlaylist(id = "", name = "Broken"),
            )
        assertEquals(listOf("p1", "p2"), visibleSpotifyLibraryPlaylists(playlists, PlaylistSourceFilter.ALL, "", emptySet()).map { it.id })
        assertEquals(listOf("p2"), visibleSpotifyLibraryPlaylists(playlists, PlaylistSourceFilter.ALL, "", setOf("p1")).map { it.id })
        // No filtro "Spotify" a cópia do app não está na lista, então a playlist do Spotify continua.
        assertEquals(listOf("p1", "p2"), visibleSpotifyLibraryPlaylists(playlists, PlaylistSourceFilter.SPOTIFY, "", setOf("p1")).map { it.id })
        assertEquals(listOf("p1"), visibleSpotifyLibraryPlaylists(playlists, PlaylistSourceFilter.ALL, "  road ", emptySet()).map { it.id })
        assertTrue(visibleSpotifyLibraryPlaylists(playlists, PlaylistSourceFilter.APP, "", emptySet()).isEmpty())
        assertTrue(matchesPlaylistQuery("Anything", "   "))
        assertFalse(matchesPlaylistQuery("Focus", "road"))
    }

    @Test
    fun `editable Spotify copies hide the same Spotify playlist too`() {
        val ids =
            copiedSpotifyPlaylistIds(
                listOf(
                    PlaylistEntity(name = "Mirror", spotifyId = "p1"),
                    PlaylistEntity(name = "Top Indies", spotifySourceId = "p2"),
                    PlaylistEntity(name = "Mine"),
                    PlaylistEntity(name = "Blank", spotifySourceId = " "),
                ),
            )
        assertEquals(setOf("p1", "p2"), ids)
        val playlists = listOf(SpotifyPlaylist(id = "p1", name = "Mirror"), SpotifyPlaylist(id = "p2", name = "Top Indies"), SpotifyPlaylist(id = "p3", name = "New"))
        assertEquals(listOf("p3"), visibleSpotifyLibraryPlaylists(playlists, PlaylistSourceFilter.ALL, "", ids).map { it.id })
    }

    @Test
    fun `a Spotify mirror is hidden when the app has its editable copy`() {
        val copy = PlaylistEntity(name = "Top Indies", spotifySourceId = "p1")
        val mirror = PlaylistEntity(name = "Top Indies", spotifyId = "p1", isEditable = false)
        val otherMirror = PlaylistEntity(name = "Focus", spotifyId = "p2", isEditable = false)
        val youtube = PlaylistEntity(name = "Tudao", browseId = "VLx", spotifyId = "p1")
        val mine = PlaylistEntity(name = "Mine")
        val shown = withoutSpotifyMirrorsOfCopies(listOf(copy, mirror, otherMirror, youtube, mine)) { it }
        assertEquals(listOf(copy, otherMirror, youtube, mine), shown)
        assertEquals(listOf(mirror), withoutSpotifyMirrorsOfCopies(listOf(mirror)) { it })
    }

    @Test
    fun `detail routes of every source collapse the expanded player`() {
        listOf(
            "artist/x", "album/x", "spotify_album/x", "spotify_playlist/x", "spotify_artist/x",
            "spotify_liked_songs",
            "online_playlist/x", "local_playlist/x", "auto_playlist/liked", "top_playlist/50", "smart_playlist/p",
        ).forEach { assertTrue(it, it.shouldCollapsePlayerOnEnter()) }
        assertFalse("library".shouldCollapsePlayerOnEnter())
        assertFalse((null as String?).shouldCollapsePlayerOnEnter())
    }

    @Test
    fun `album download badge counts every offline alias of a track`() {
        val tracks = liked
        assertEquals(HeaderDownloadState.None, spotifyTracksDownloadState(tracks, emptySet(), downloadActive = false))
        assertEquals(
            HeaderDownloadState.Partial(1f / 3),
            spotifyTracksDownloadState(tracks, setOf("spotify:$idA"), downloadActive = false),
        )
        assertEquals(
            HeaderDownloadState.Completed,
            spotifyTracksDownloadState(tracks, setOf("spotify:$idA", idB, "spotify:$idC"), downloadActive = false),
        )
        assertEquals(HeaderDownloadState.Partial(0f), spotifyTracksDownloadState(tracks, emptySet(), downloadActive = true))
    }
}
