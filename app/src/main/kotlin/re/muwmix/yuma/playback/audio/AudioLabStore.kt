/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import re.muwmix.yuma.audiodsp.AudioLabEqPreset
import re.muwmix.yuma.audiodsp.AudioLabEqSettings
import re.muwmix.yuma.audiodsp.AudioLabSoundProfiles
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.audiodsp.EightDParams
import re.muwmix.yuma.audiodsp.LoudnessParams
import re.muwmix.yuma.audiodsp.ReverbParams
import re.muwmix.yuma.audiodsp.SpatialParams
import re.muwmix.yuma.car.CarAudioProfile
import re.muwmix.yuma.constants.AudioLabStateJsonKey
import re.muwmix.yuma.playback.audio.pass.SilencedByOutput
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(FlowPreview::class)
@Singleton
class AudioLabStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val equalizerService: EqualizerService,
    private val audioFxService: AudioFxService,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _state = MutableStateFlow(AudioLabState())
    val state: StateFlow<AudioLabState> = _state.asStateFlow()

    private val _bypassed = MutableStateFlow(false)
    val bypassed: StateFlow<Boolean> = _bypassed.asStateFlow()

    private val _activeCarProfile = MutableStateFlow<CarAudioProfile?>(null)
    val activeCarProfile: StateFlow<CarAudioProfile?> = _activeCarProfile.asStateFlow()

    private val _connectedCarName = MutableStateFlow<String?>(null)
    val connectedCarName: StateFlow<String?> = _connectedCarName.asStateFlow()

    @Volatile
    private var eqBeforeCar: AudioLabEqSettings? = null

    private val stateLock = Any()

    @Volatile
    private var bypassedBeforeCar: Boolean? = null

    val isDspEqActive: StateFlow<Boolean> = equalizerService.isActiveFlow

    // DSP fica em bypass ate o estado salvo ser lido do DataStore: nenhum efeito
    // e aplicado com valores padrao/antigos antes da primeira leitura real.
    @Volatile
    private var stateLoaded = false

    @Volatile
    private var mutatedBeforeLoad = false

    private val loaded = CompletableDeferred<Unit>()

    /** Espera o estado salvo. Quem altera o som sozinho espera antes, ou trabalharia sobre os valores padrão. */
    suspend fun awaitState() = loaded.await()

    /** O estado sem a curva temporária do fone ou carro: só o que a pessoa escolheu. */
    val ownState: AudioLabState
        get() = synchronized(stateLock) { _state.value.withOwnEq() }

    private fun AudioLabState.withOwnEq(): AudioLabState =
        eqBeforeCar?.takeIf { _activeCarProfile.value != null }?.let { copy(eq = it) } ?: this

    init {
        scope.launch {
            val initialJson = dataStore.data.firstOrNull()?.get(AudioLabStateJsonKey)
            val initialState = initialJson?.let { AudioLabStateCodec.decode(it) } ?: AudioLabState()
            val effectiveState =
                synchronized(stateLock) {
                    if (!mutatedBeforeLoad) {
                        _state.value = initialState
                    }
                    stateLoaded = true
                    _state.value
                }
            pushToDsp(effectiveState)
            loaded.complete(Unit)

            _state
                .drop(1)
                .debounce(350L)
                .collect { currentState ->
                    try {
                        // Nunca sobrescreve o EQ salvo do fone com o EQ temporário aplicado ao conectar no carro.
                        val snapshot = synchronized(stateLock) { currentState.withOwnEq() }
                        val encoded = AudioLabStateCodec.encode(snapshot)
                        dataStore.edit { prefs ->
                            prefs[AudioLabStateJsonKey] = encoded
                        }
                    } catch (e: Exception) {
                        reportException(e)
                    }
                }
        }
    }

    fun pushToDsp(state: AudioLabState) {
        if (!stateLoaded || _bypassed.value) {
            equalizerService.disable()
            audioFxService.reverb = ReverbParams(enabled = false)
            audioFxService.loudness = LoudnessParams(enabled = false)
            audioFxService.spatial = SpatialParams(enabled = false)
            audioFxService.eightD = EightDParams(enabled = false)
            return
        }
        if (state.eq.enabled) {
            equalizerService.apply(state.eq.toParametricEq())
        } else {
            equalizerService.disable()
        }
        audioFxService.reverb = state.reverb
        audioFxService.loudness = state.loudness
        audioFxService.spatial = state.spatial
        audioFxService.eightD = state.eightD
    }

    fun setBypassed(bypassed: Boolean) {
        _bypassed.value = bypassed
        pushToDsp(_state.value)
    }

    fun toggleBypass() {
        setBypassed(!_bypassed.value)
    }

    fun applySoundProfile(profileId: String) {
        val next = synchronized(stateLock) {
            mutatedBeforeLoad = true
            _bypassed.value = false
            _state.updateAndGet { current -> AudioLabSoundProfiles.apply(current, profileId) }
        }
        pushToDsp(next)
    }

    fun setEqEnabled(enabled: Boolean) {
        val next = synchronized(stateLock) {
            mutatedBeforeLoad = true
            _state.updateAndGet { current -> current.copy(eq = current.eq.copy(enabled = enabled)) }
        }
        pushToDsp(next)
    }

    fun applyEqPreset(preset: AudioLabEqPreset) {
        val next = synchronized(stateLock) {
            mutatedBeforeLoad = true
            _state.updateAndGet { current ->
                current.copy(
                    eq = current.eq.copy(
                        presetId = preset.id,
                        preampDb = preset.preampDb,
                        bandGainsDb = preset.gainsDb,
                    ),
                )
            }
        }
        pushToDsp(next)
    }

    fun applyCarProfile(
        profile: CarAudioProfile?,
        deviceName: String? = null,
    ) {
        val next = synchronized(stateLock) {
            _connectedCarName.value = deviceName?.takeIf(String::isNotBlank)
            if (profile == null) {
                if (_activeCarProfile.value == null) return
                val restoreEq = eqBeforeCar
                val restoreBypass = bypassedBeforeCar
                _activeCarProfile.value = null
                eqBeforeCar = null
                bypassedBeforeCar = null
                if (restoreBypass != null) _bypassed.value = restoreBypass
                if (restoreEq != null) {
                    mutatedBeforeLoad = true
                    _state.update { it.copy(eq = restoreEq) }
                }
                _state.value
            } else {
                if (_activeCarProfile.value?.id == profile.id && _state.value.eq.enabled) return
                if (_activeCarProfile.value == null) {
                    eqBeforeCar = _state.value.eq
                    bypassedBeforeCar = _bypassed.value
                }
                _activeCarProfile.value = profile
                _bypassed.value = false
                mutatedBeforeLoad = true
                val preset = profile.toEqPreset()
                _state.updateAndGet { current ->
                    current.copy(
                        eq = current.eq.copy(
                            enabled = true,
                            presetId = preset.id,
                            preampDb = preset.preampDb,
                            bandGainsDb = preset.gainsDb,
                        ),
                    )
                }
            }
        }
        pushToDsp(next)
    }

    fun applyAutoEq(profile: AutoEqProfile) {
        _bypassed.value = false
        _state.update { current ->
            current.copy(
                eq = current.eq.copy(
                    enabled = true,
                    presetId = profile.id,
                    preampDb = profile.preampDb,
                    bandGainsDb = profile.bandGainsDb,
                ),
            )
        }
        pushToDsp(_state.value)
    }

    fun setEqPreamp(preampDb: Float) {
        _state.update { current ->
            current.copy(eq = current.eq.copy(preampDb = preampDb, presetId = "custom"))
        }
        pushToDsp(_state.value)
    }

    fun setEqBandGain(bandIndex: Int, gainDb: Float) {
        _state.update { current ->
            val bands = current.eq.bandGainsDb.toMutableList()
            if (bandIndex in bands.indices) {
                bands[bandIndex] = gainDb
            }
            current.copy(eq = current.eq.copy(bandGainsDb = bands, presetId = "custom"))
        }
        pushToDsp(_state.value)
    }

    fun resetEq() {
        _state.update { current ->
            current.copy(eq = AudioLabEqSettings())
        }
        pushToDsp(_state.value)
    }

    fun updateReverb(transform: (ReverbParams) -> ReverbParams) {
        _state.update { current ->
            current.copy(reverb = transform(current.reverb))
        }
        pushToDsp(_state.value)
    }

    fun updateLoudness(transform: (LoudnessParams) -> LoudnessParams) {
        _state.update { current ->
            current.copy(loudness = transform(current.loudness))
        }
        pushToDsp(_state.value)
    }

    fun updateSpatial(transform: (SpatialParams) -> SpatialParams) {
        _state.update { current ->
            current.copy(spatial = transform(current.spatial))
        }
        pushToDsp(_state.value)
    }

    fun updateEightD(transform: (EightDParams) -> EightDParams) {
        _state.update { current ->
            current.copy(eightD = transform(current.eightD))
        }
        pushToDsp(_state.value)
    }

    /** Devolve efeitos desligados por uma saída, também no EQ que volta quando o fone ou carro desconectar. */
    internal fun giveBack(silenced: SilencedByOutput) {
        eqBeforeCar = eqBeforeCar?.let { silenced.giveBackTo(_state.value.copy(eq = it)).eq }
        _state.update(silenced::giveBackTo)
        pushToDsp(_state.value)
    }

    fun resetAllFx() {
        _state.value = AudioLabState()
        pushToDsp(_state.value)
    }
}
