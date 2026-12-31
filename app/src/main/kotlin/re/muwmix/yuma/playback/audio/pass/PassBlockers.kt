/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import kotlinx.serialization.Serializable
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.AutomixEnabledKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey
import re.muwmix.yuma.playback.audio.AudioLabStore
import re.muwmix.yuma.playback.crossmix.effectiveTransitionMode
import kotlin.math.abs

enum class PassBlocker { EQUALIZER, AUDIO_FX, VOLUME, NORMALIZATION, SPEED, TRANSITIONS, SILENCE_OR_HAPTICS }

data class LabSound(
    val eq: Boolean = false,
    val reverb: Boolean = false,
    val loudness: Boolean = false,
    val spatial: Boolean = false,
    val mono: Boolean = false,
    val eightD: Boolean = false,
    val speed: Float = 1f,
    val pitch: Float = 1f,
) {
    companion object {
        fun of(state: AudioLabState, speed: Float = 1f, pitch: Float = 1f): LabSound = LabSound(
            eq = state.eq.enabled,
            reverb = state.reverb.enabled,
            loudness = state.loudness.enabled,
            spatial = state.spatial.enabled,
            mono = state.spatial.mono,
            eightD = state.eightD.enabled,
            speed = speed,
            pitch = pitch,
        )
    }
}

fun passBlockersOf(prefs: Preferences, lab: LabSound, playerVolume: Float): Set<PassBlocker> = buildSet {
    if (lab.eq) add(PassBlocker.EQUALIZER)
    if (lab.reverb || lab.loudness || lab.spatial || lab.mono || lab.eightD) add(PassBlocker.AUDIO_FX)
    if (playerVolume < 0.999f) add(PassBlocker.VOLUME)
    if (prefs[AudioNormalizationKey] ?: false) add(PassBlocker.NORMALIZATION)
    if (abs(lab.speed - 1f) > 0.001f || abs(lab.pitch - 1f) > 0.001f) add(PassBlocker.SPEED)
    if (prefs.effectiveTransitionMode() != TransitionMode.OFF) add(PassBlocker.TRANSITIONS)
    if (prefs[SkipSilenceKey] ?: false) add(PassBlocker.SILENCE_OR_HAPTICS)
}

@Serializable
data class PassBlockersBefore(
    val normalization: Boolean?,
    val crossfade: Boolean?,
    val skipSilence: Boolean?,
    val eq: Boolean,
    val reverb: Boolean,
    val loudness: Boolean,
    val spatial: Boolean,
    val mono: Boolean,
    val eightD: Boolean,
    val playerVolume: Float,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    /** Null nos registros antigos, que só guardavam [crossfade]. */
    val transitionMode: String? = null,
    val automix: Boolean? = null,
) {
    companion object {
        fun of(prefs: Preferences, state: AudioLabState, playerVolume: Float, speed: Float = 1f, pitch: Float = 1f): PassBlockersBefore {
            return PassBlockersBefore(
                normalization = prefs[AudioNormalizationKey],
                crossfade = prefs[CrossfadeEnabledKey],
                skipSilence = prefs[SkipSilenceKey],
                eq = state.eq.enabled,
                reverb = state.reverb.enabled,
                loudness = state.loudness.enabled,
                spatial = state.spatial.enabled,
                mono = state.spatial.mono,
                eightD = state.eightD.enabled,
                playerVolume = playerVolume,
                speed = speed,
                pitch = pitch,
                transitionMode = prefs.effectiveTransitionMode().name,
                automix = prefs[AutomixEnabledKey],
            )
        }
    }
}

fun MutablePreferences.restorePassBlockers(before: PassBlockersBefore) {
    fun <T> put(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }
    put(AudioNormalizationKey, before.normalization)
    put(CrossfadeEnabledKey, before.crossfade)
    put(SkipSilenceKey, before.skipSilence)
    if (before.automix != null) put(AutomixEnabledKey, before.automix)
    before.transitionMode?.let { this[TransitionModeKey] = it }
}

fun AudioLabStore.restorePassBlockers(before: PassBlockersBefore) {
    setEqEnabled(before.eq)
    updateReverb { it.copy(enabled = before.reverb) }
    updateLoudness { it.copy(enabled = before.loudness) }
    updateSpatial { it.copy(enabled = before.spatial, mono = before.mono) }
    updateEightD { it.copy(enabled = before.eightD) }
}

fun MutablePreferences.clearPassBlockers() {
    this[AudioNormalizationKey] = false
    this[CrossfadeEnabledKey] = false
    this[SkipSilenceKey] = false
    this[AutomixEnabledKey] = false
    this[TransitionModeKey] = TransitionMode.OFF.name
}

fun AudioLabStore.clearPassBlockers() {
    // Sem encerrar a curva do fone ou carro, desconectar traria de volta o EQ de antes dela.
    applyCarProfile(null, connectedCarName.value)
    setEqEnabled(false)
    updateReverb { it.copy(enabled = false) }
    updateLoudness { it.copy(enabled = false) }
    updateSpatial { it.copy(enabled = false, mono = false) }
    updateEightD { it.copy(enabled = false) }
}
