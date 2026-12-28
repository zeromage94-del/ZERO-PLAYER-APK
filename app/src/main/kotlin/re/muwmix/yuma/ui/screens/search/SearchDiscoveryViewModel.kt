/*
 * ArchiveTune (2026)
 * Â© Rukamori â€” github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package re.muwmix.yuma.ui.screens.search

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.network.NetworkMonitor
import re.muwmix.yuma.network.onNetworkReconnected
import re.muwmix.yuma.search.LoadSearchDiscoveryUseCase
import re.muwmix.yuma.search.SearchDiscoveryUiModel
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject

sealed interface SearchDiscoveryScreenState {
    data object Loading : SearchDiscoveryScreenState

    data class Success(
        val data: SearchDiscoveryUiModel,
        val isCached: Boolean = false,
    ) : SearchDiscoveryScreenState

    data object Empty : SearchDiscoveryScreenState

    data class Error(
        @StringRes val messageResId: Int,
    ) : SearchDiscoveryScreenState
}

@HiltViewModel
class SearchDiscoveryViewModel
    @Inject
    constructor(
        private val loadSearchDiscovery: LoadSearchDiscoveryUseCase,
        private val networkMonitor: NetworkMonitor,
    ) : ViewModel() {
        private val _state = MutableStateFlow<SearchDiscoveryScreenState>(SearchDiscoveryScreenState.Loading)
        val state: StateFlow<SearchDiscoveryScreenState> = _state.asStateFlow()

        private var loadJob: Job? = null

        init {
            viewModelScope.launch {
                val cached = runCatching { loadSearchDiscovery.loadCached() }.getOrNull()
                if (cached != null && !cached.isEmpty && _state.value !is SearchDiscoveryScreenState.Success) {
                    _state.value = SearchDiscoveryScreenState.Success(cached, isCached = true)
                }
                load(force = false)
            }
            viewModelScope.launch {
                networkMonitor.isOnline.onNetworkReconnected().collect {
                    val current = _state.value
                    val shouldReload =
                        current is SearchDiscoveryScreenState.Error ||
                            current is SearchDiscoveryScreenState.Empty ||
                            current is SearchDiscoveryScreenState.Loading ||
                            (current is SearchDiscoveryScreenState.Success && current.isCached)
                    if (shouldReload) {
                        load(force = true)
                    }
                }
            }
        }

        fun retry() {
            load(force = true)
        }

        private fun load(force: Boolean = false) {
            if (!force && loadJob?.isActive == true) return
            loadJob?.cancel()
            if (_state.value !is SearchDiscoveryScreenState.Success) {
                _state.value = SearchDiscoveryScreenState.Loading
            }
            loadJob =
                viewModelScope.launch {
                    val previousState = _state.value
                    val nextState =
                        try {
                            loadSearchDiscovery()
                                .fold(
                                    onSuccess = { data ->
                                        if (data.isEmpty) {
                                            if (previousState is SearchDiscoveryScreenState.Success) {
                                                previousState
                                            } else {
                                                SearchDiscoveryScreenState.Empty
                                            }
                                        } else if (!force && previousState is SearchDiscoveryScreenState.Success) {
                                            // A página já está na tela: a nova fica salva para a próxima abertura.
                                            // Trocar agora mudaria os itens de lugar na hora do toque.
                                            previousState.copy(isCached = false)
                                        } else {
                                            SearchDiscoveryScreenState.Success(data, isCached = false)
                                        }
                                    },
                                    onFailure = {
                                        reportException(it)
                                        if (previousState is SearchDiscoveryScreenState.Success) {
                                            previousState
                                        } else {
                                            SearchDiscoveryScreenState.Error(R.string.error_unknown)
                                        }
                                    },
                                )
                        } catch (throwable: Throwable) {
                            if (throwable is CancellationException) throw throwable
                            reportException(throwable)
                            if (previousState is SearchDiscoveryScreenState.Success) {
                                previousState
                            } else {
                                SearchDiscoveryScreenState.Error(R.string.error_unknown)
                            }
                        }
                    _state.value = nextState
                }
        }
    }
