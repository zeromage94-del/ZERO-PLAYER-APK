/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.audiodsp.AudioLabEqPreset
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.audiodsp.EightDParams
import re.muwmix.yuma.audiodsp.LoudnessParams
import re.muwmix.yuma.audiodsp.ReverbParams
import re.muwmix.yuma.audiodsp.SpatialParams
import re.muwmix.yuma.playback.audio.AudioFxService
import re.muwmix.yuma.playback.audio.AudioLabStore
import re.muwmix.yuma.playback.audio.AutoEqCatalog
import re.muwmix.yuma.playback.audio.AutoEqEntry
import re.muwmix.yuma.playback.audio.AutoEqProfile
import java.io.IOException
import javax.inject.Inject

data class AutoEqSearchState(
    val query: String = "",
    val results: List<AutoEqEntry> = emptyList(),
    /** Quantos fones o índice tem; 0 enquanto ele não foi lido. */
    val total: Int = 0,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

@HiltViewModel
class AudioLabViewModel @Inject constructor(
    private val store: AudioLabStore,
    private val audioFxService: AudioFxService,
    private val autoEqCatalog: AutoEqCatalog,
) : ViewModel() {

    private val _autoEqSearch = MutableStateFlow(AutoEqSearchState())
    val autoEqSearch: StateFlow<AutoEqSearchState> = _autoEqSearch.asStateFlow()
    private var autoEqSearchJob: Job? = null

    fun searchAutoEq(query: String) {
        _autoEqSearch.update { it.copy(query = query, failed = false) }
        autoEqSearchJob?.cancel()
        autoEqSearchJob = viewModelScope.launch {
            _autoEqSearch.update { it.copy(loading = true) }
            try {
                val entries = autoEqCatalog.entries()
                val results = withContext(Dispatchers.Default) { AutoEqCatalog.search(entries, query) }
                _autoEqSearch.update { it.copy(results = results, total = entries.size, loading = false) }
            } catch (e: IOException) {
                _autoEqSearch.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    /** [onApplied] recebe null quando a curva não pôde ser baixada. */
    fun applyAutoEqEntry(
        entry: AutoEqEntry,
        onApplied: (AutoEqProfile?) -> Unit,
    ) {
        viewModelScope.launch {
            val profile = try {
                autoEqCatalog.load(entry)
            } catch (e: IOException) {
                null
            }
            profile?.let(store::applyAutoEq)
            onApplied(profile)
        }
    }

    val state: StateFlow<AudioLabState> = store.state
    val bypassed: StateFlow<Boolean> = store.bypassed

    val loudnessReductionDb: Float
        get() = audioFxService.loudnessReductionDb

    fun setEqEnabled(enabled: Boolean) {
        store.setEqEnabled(enabled)
    }

    fun applyEqPreset(preset: AudioLabEqPreset) {
        store.applyEqPreset(preset)
    }

    fun applyAutoEq(profile: re.muwmix.yuma.playback.audio.AutoEqProfile) {
        store.applyAutoEq(profile)
    }

    fun setEqPreamp(preampDb: Float) {
        store.setEqPreamp(preampDb)
    }

    fun setEqBandGain(bandIndex: Int, gainDb: Float) {
        store.setEqBandGain(bandIndex, gainDb)
    }

    fun resetEq() {
        store.resetEq()
    }

    fun updateReverb(transform: (ReverbParams) -> ReverbParams) {
        store.updateReverb(transform)
    }

    fun updateLoudness(transform: (LoudnessParams) -> LoudnessParams) {
        store.updateLoudness(transform)
    }

    fun updateSpatial(transform: (SpatialParams) -> SpatialParams) {
        store.updateSpatial(transform)
    }

    fun updateEightD(transform: (EightDParams) -> EightDParams) {
        store.updateEightD(transform)
    }

    fun resetAllFx() {
        store.resetAllFx()
    }

    fun toggleBypass() = store.toggleBypass()

    fun setBypassed(bypassed: Boolean) = store.setBypassed(bypassed)

    fun applySoundProfile(profileId: String) = store.applySoundProfile(profileId)
}
