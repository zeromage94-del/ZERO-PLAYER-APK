package re.muwmix.yuma.spotify

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.screens.playlist.download.toSimpleAlbum
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject

@Immutable
sealed interface SpotifyAlbumUiState {
    data object Loading : SpotifyAlbumUiState

    data class Success(
        val album: SpotifyAlbum,
        val tracks: List<SpotifyTrack>,
    ) : SpotifyAlbumUiState

    data class Error(
        val messageResId: Int,
    ) : SpotifyAlbumUiState
}

@HiltViewModel
class SpotifyAlbumViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        val albumId: String =
            savedStateHandle.get<String>("albumId")
                .orEmpty()
                .removePrefix("spotify:album:")
                .removePrefix("spotify:")

        private val _uiState = MutableStateFlow<SpotifyAlbumUiState>(SpotifyAlbumUiState.Loading)
        val uiState: StateFlow<SpotifyAlbumUiState> = _uiState.asStateFlow()

        /** Puxar para atualizar com o álbum já na tela: o conteúdo fica e só o indicador gira. */
        private val _isRefreshing = MutableStateFlow(false)
        val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

        init {
            loadAlbum()
        }

        fun loadAlbum() {
            if (albumId.isBlank()) {
                _uiState.value = SpotifyAlbumUiState.Error(R.string.error_unknown)
                return
            }
            if (_isRefreshing.value) return
            val hasContent = _uiState.value is SpotifyAlbumUiState.Success
            viewModelScope.launch(Dispatchers.IO) {
                if (hasContent) _isRefreshing.value = true else _uiState.value = SpotifyAlbumUiState.Loading
                try {
                    Spotify.album(albumId)
                        .onSuccess { album ->
                            // As faixas do álbum vêm sem o álbum: preenchido aqui, a fila, o menu e o download
                            // recebem capa, nome do álbum e número da faixa.
                            val simpleAlbum = album.toSimpleAlbum()
                            val tracks =
                                album.tracks?.items.orEmpty().mapIndexed { index, track ->
                                    val enriched = if (track.album == null) track.copy(album = simpleAlbum) else track
                                    enriched.copy(trackNumber = enriched.trackNumber ?: (index + 1))
                                }
                            _uiState.value = SpotifyAlbumUiState.Success(album = album, tracks = tracks)
                        }
                        .onFailure { error ->
                            if (error is CancellationException) throw error
                            reportException(error)
                            // Falha ao atualizar mantém o álbum que já estava na tela.
                            if (!hasContent) _uiState.value = SpotifyAlbumUiState.Error(R.string.error_unknown)
                        }
                } finally {
                    _isRefreshing.value = false
                }
            }
        }
    }
