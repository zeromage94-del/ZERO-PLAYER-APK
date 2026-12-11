/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.utils.ColorExtractor
import javax.inject.Inject

@HiltViewModel
class AccountSettingsViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow(AccountUiState())
    val uiState: StateFlow<AccountUiState> = _uiState.asStateFlow()

    /**
     * Processes avatar ARGB pixel array asynchronously on Dispatchers.IO.
     */
    fun processAvatarPixels(pixels: IntArray) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isExtractingColor = true) }
            val hex = ColorExtractor.extractVibrantHex(pixels)
            _uiState.update { it.copy(extractedColorHex = hex, isExtractingColor = false) }
        }
    }
}
