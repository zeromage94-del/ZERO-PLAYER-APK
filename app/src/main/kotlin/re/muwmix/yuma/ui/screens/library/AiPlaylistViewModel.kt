/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.ai.hasAiKey
import re.muwmix.yuma.library.AiPlaylistResult
import re.muwmix.yuma.library.CreateAiPlaylistUseCase
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

sealed interface AiPlaylistUiState {
    data object Idle : AiPlaylistUiState

    data object Choosing : AiPlaylistUiState

    data class Searching(
        val searched: Int,
        val total: Int,
    ) : AiPlaylistUiState

    data class Created(
        val result: AiPlaylistResult,
    ) : AiPlaylistUiState

    data class Failed(
        val message: String,
    ) : AiPlaylistUiState
}

@HiltViewModel
class AiPlaylistViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val createAiPlaylist: CreateAiPlaylistUseCase,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow<AiPlaylistUiState>(AiPlaylistUiState.Idle)
        val uiState: StateFlow<AiPlaylistUiState> = _uiState.asStateFlow()

        val hasAiKey: StateFlow<Boolean> =
            context.dataStore.data
                .map { it.hasAiKey() }
                .stateIn(viewModelScope, SharingStarted.Eagerly, false)

        private var job: Job? = null

        fun create(request: String) {
            if (request.isBlank() || job?.isActive == true) return
            _uiState.value = AiPlaylistUiState.Choosing
            job =
                viewModelScope.launch(Dispatchers.IO) {
                    _uiState.value =
                        try {
                            createAiPlaylist(request) { searched, total ->
                                if (isActive) _uiState.value = AiPlaylistUiState.Searching(searched, total)
                            }?.let { AiPlaylistUiState.Created(it) }
                                ?: AiPlaylistUiState.Failed(context.getString(R.string.ai_playlist_nothing_found))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "AI playlist failed")
                            val reason =
                                if (e is IOException) {
                                    context.getString(R.string.error_no_internet)
                                } else {
                                    e.localizedMessage ?: e.toString()
                                }
                            AiPlaylistUiState.Failed(context.getString(R.string.ai_playlist_failed, reason))
                        }
                }
        }

        /** Fecha o pedido: cancela o que estiver em andamento e volta ao início. */
        fun reset() {
            job?.cancel()
            job = null
            _uiState.value = AiPlaylistUiState.Idle
        }
    }
