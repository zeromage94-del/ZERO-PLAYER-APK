/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import kotlinx.coroutines.sync.withLock

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject

@HiltViewModel
class SpotifyLikedSongsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val repository: SpotifyLibraryRepository,
    ) : ViewModel() {
        private val _tracks = MutableStateFlow<List<SpotifyTrack>>(emptyList())
        val tracks = _tracks.asStateFlow()

        private val _total = MutableStateFlow(0)
        val total = _total.asStateFlow()

        private val _isLoading = MutableStateFlow(true)
        val isLoading = _isLoading.asStateFlow()

        private val _isRefreshing = MutableStateFlow(false)
        val isRefreshing = _isRefreshing.asStateFlow()

        private val _error = MutableStateFlow<String?>(null)
        val error = _error.asStateFlow()

        private val _isLoadingMore = MutableStateFlow(false)
        val isLoadingMore = _isLoadingMore.asStateFlow()

        /** Uma página por vez: rolar a tela e carregar tudo juntos repetiriam o mesmo offset. */
        private val pagingMutex = kotlinx.coroutines.sync.Mutex()

        /**
         * Posição da próxima página na lista do Spotify, lida e escrita com [pagingMutex]. Não é o tamanho de
         * [_tracks]: faixa ilegível ou arquivo local ocupa posição lá e não aparece aqui.
         */
        private var nextOffset = 0

        init {
            viewModelScope.launch {
                repository.likedSongs.collect { tracks ->
                    pagingMutex.withLock {
                        _tracks.value = tracks
                        // O repositório não diz quantos itens descartou: recomeça daqui, e [loadNextPage] ignora os repetidos.
                        nextOffset = tracks.size
                    }
                    if (tracks.isNotEmpty()) _isLoading.value = false
                }
            }
            viewModelScope.launch {
                repository.likedSongsTotal.collect { total ->
                    if (total > 0) {
                        _total.value = total
                    }
                }
            }
            loadLikedSongs()
        }

        fun loadLikedSongs() {
            viewModelScope.launch(Dispatchers.IO) {
                _isLoading.value = true
                _error.value = null
                try {
                    repository.restoreCachedLikedSongs()
                    repository.refreshLikedSongsTotal()
                    if (repository.likedSongs.value.isEmpty()) {
                        repository.refreshLikedSongs()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportException(e)
                    _error.value = e.message
                } finally {
                    // Conta sem curtidas: a lista continua vazia e o coletor nunca encerrava o carregamento.
                    _isLoading.value = false
                }
            }
        }

        fun refresh() {
            viewModelScope.launch(Dispatchers.IO) {
                _isRefreshing.value = true
                try {
                    repository.refreshLikedSongsTotal()
                    repository.refreshLikedSongs()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportException(e)
                    _error.value = e.message
                } finally {
                    _isRefreshing.value = false
                }
            }
        }

        fun retry() = loadLikedSongs()

        fun clearError() {
            _error.value = null
        }

        /**
         * Todas as curtidas, buscando as páginas que faltam: ordenar, baixar ou exportar só o que já rolou
         * na tela deixava a lista pela metade. Falha de página sobe como exceção para quem chamou avisar.
         */
        suspend fun loadAllTracks(): List<SpotifyTrack> =
            pagingMutex.withLock {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    while (loadNextPage()) {
                        // Cada volta traz uma página.
                    }
                    _tracks.value
                }
            }

        /** Dispara [loadAllTracks] para a tela (ordenação fora da ordem da API). */
        fun ensureAllLoaded() {
            viewModelScope.launch {
                try {
                    loadAllTracks()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportException(e)
                    _error.value = e.message
                }
            }
        }

        fun loadMoreSongs() {
            if (_isLoadingMore.value) return
            _isLoadingMore.value = true
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    pagingMutex.withLock {
                        // Página sem faixa nova não muda a lista, e a tela só pede outra quando a lista muda.
                        val shown = _tracks.value.size
                        while (loadNextPage() && _tracks.value.size == shown) {
                            // Segue até aparecer faixa nova ou a lista acabar.
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportException(e)
                    _error.value = e.message
                } finally {
                    _isLoadingMore.value = false
                }
            }
        }

        /** Lê uma página, com [pagingMutex]. Devolve false quando a lista acabou. */
        private suspend fun loadNextPage(): Boolean {
            val currentTotal = _total.value
            if (currentTotal != 0 && nextOffset >= currentTotal) return false
            val page = repository.likedSongsPage(limit = 50, offset = nextOffset)
            _total.value = page.total
            val advanced = page.rawItemCount ?: page.items.size
            if (advanced <= 0) return false
            nextOffset += advanced
            val knownIds = _tracks.value.mapTo(HashSet()) { it.id }
            val newTracks = page.items.filter { knownIds.add(it.id) }
            if (newTracks.isNotEmpty()) {
                _tracks.value = _tracks.value + newTracks
            }
            return true
        }

    }