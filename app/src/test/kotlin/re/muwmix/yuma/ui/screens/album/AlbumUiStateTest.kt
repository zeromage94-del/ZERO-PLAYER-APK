package re.muwmix.yuma.ui.screens.album

import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.db.entities.AlbumEntity
import re.muwmix.yuma.db.entities.AlbumWithSongs
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity

class AlbumUiStateTest {
    private fun album(vararg songIds: String) =
        AlbumWithSongs(
            album = AlbumEntity(id = "MPRE1", title = "Album", songCount = songIds.size, duration = 0),
            artists = emptyList(),
            songs = songIds.map { Song(song = SongEntity(id = it, title = it), artists = emptyList()) },
        )

    @Test
    fun savedAlbumWithoutSongsShowsTheErrorInsteadOfLoadingForever() {
        assertEquals(AlbumUiState.Error(false), albumUiStateOf(album(), FetchState.Failed()))
        assertEquals(AlbumUiState.Error(true), albumUiStateOf(null, FetchState.Failed(isNotFound = true)))
    }

    @Test
    fun savedSongsStayOnScreenWhateverTheFetchSays() {
        listOf(FetchState.Pending, FetchState.Success, FetchState.Failed()).forEach { fetch ->
            assertEquals(AlbumUiState.Content, albumUiStateOf(album("a"), fetch))
        }
    }

    @Test
    fun loadingOnlyWhileTheAnswerIsOnItsWay() {
        assertEquals(AlbumUiState.Loading, albumUiStateOf(null, FetchState.Pending))
        assertEquals(AlbumUiState.Loading, albumUiStateOf(album(), FetchState.Pending))
        // Gravado no banco, mas a consulta ainda não emitiu.
        assertEquals(AlbumUiState.Loading, albumUiStateOf(null, FetchState.Success))
        assertEquals(AlbumUiState.Empty, albumUiStateOf(album(), FetchState.Success))
    }
}
