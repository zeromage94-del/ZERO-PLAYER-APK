/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.PageCache
import re.muwmix.yuma.utils.PageSource
import re.muwmix.yuma.utils.reportException

@HiltViewModel
class SpotifyPlaylistViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: SpotifyLibraryRepository,
        private val pageCache: PageCache,
    ) : ViewModel() {
        val playlistId: String = savedStateHandle.get<String>("playlistId").orEmpty()

        private val _uiState = MutableStateFlow(SpotifyPlaylistUiState(isLoading = true))
        val uiState: StateFlow<SpotifyPlaylistUiState> = _uiState.asStateFlow()

        init {
            load(isOpening = true)
        }

        fun reload() = load(isOpening = false)

        private fun load(isOpening: Boolean) {
            if (playlistId.isBlank()) {
                _uiState.value = SpotifyPlaylistUiState(errorMessage = "Missing Spotify playlist")
                return
            }
            viewModelScope.launch(Dispatchers.IO) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                val saved = if (isOpening) pageCache.load(PageSource.SPOTIFY, pageName, SavedPlaylist.serializer()) else null
                // Com a playlist salva na tela, a versão nova chega sem indicador e sem apagar nada.
                if (saved != null) _uiState.value = SpotifyPlaylistUiState(playlist = saved.playlist, tracks = saved.tracks)
                try {
                    val playlist = repository.playlist(playlistId)
                    val tracks = repository.playlistTracks(playlistId)
                    _uiState.value =
                        SpotifyPlaylistUiState(
                            playlist = playlist,
                            tracks = tracks,
                            isLoading = false,
                        )
                    pageCache.save(PageSource.SPOTIFY, pageName, SavedPlaylist.serializer(), SavedPlaylist(playlist, tracks))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    reportException(error)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message.takeIf { saved == null },
                        )
                    }
                }
            }
        }

        private val pageName get() = "playlist:$playlistId"

        @Serializable
        private data class SavedPlaylist(
            val playlist: SpotifyPlaylist,
            val tracks: List<SpotifyTrack>,
        )
    }

@Immutable
data class SpotifyPlaylistUiState(
    val playlist: SpotifyPlaylist? = null,
    val tracks: List<SpotifyTrack> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)
