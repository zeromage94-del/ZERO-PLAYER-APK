/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.AutomixEnabledKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.DefaultPureSound
import re.muwmix.yuma.constants.DeviceAudioRestoreKey
import re.muwmix.yuma.constants.HiResOutputKey
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey
import re.muwmix.yuma.playback.audio.activeSystemEffects
import re.muwmix.yuma.playback.audio.clearSystemEffects
import re.muwmix.yuma.playback.crossmix.effectiveTransitionMode

private val RestoreJson = Json { ignoreUnknownKeys = true }

/**
 * O que uma saída marcada como "Áudio puro" (padrão: DAC USB) desligou ao entrar. Volta quando ela sai.
 * Só religa: o que a pessoa ligar enquanto a saída está ativa continua ligado.
 */
@Serializable
internal data class SilencedByOutput(
    val eq: Boolean,
    val reverb: Boolean,
    val loudness: Boolean,
    val spatial: Boolean,
    val mono: Boolean,
    val eightD: Boolean,
    val normalization: Boolean,
    val crossfade: Boolean,
    val automix: Boolean,
    val transitionMode: String,
    val hiResOff: Boolean,
    val systemEffects: List<String>,
    val skipSilence: Boolean = false,
) {
    fun giveBackTo(lab: AudioLabState): AudioLabState = lab.copy(
        eq = lab.eq.copy(enabled = lab.eq.enabled || eq),
        reverb = lab.reverb.copy(enabled = lab.reverb.enabled || reverb),
        loudness = lab.loudness.copy(enabled = lab.loudness.enabled || loudness),
        spatial = lab.spatial.copy(enabled = lab.spatial.enabled || spatial, mono = lab.spatial.mono || mono),
        eightD = lab.eightD.copy(enabled = lab.eightD.enabled || eightD),
    )

    companion object {
        fun of(prefs: Preferences, lab: AudioLabState) = SilencedByOutput(
            eq = lab.eq.enabled,
            reverb = lab.reverb.enabled,
            loudness = lab.loudness.enabled,
            spatial = lab.spatial.enabled,
            mono = lab.spatial.mono,
            eightD = lab.eightD.enabled,
            normalization = prefs[AudioNormalizationKey] ?: false,
            crossfade = prefs[CrossfadeEnabledKey] ?: false,
            automix = prefs[AutomixEnabledKey] ?: false,
            transitionMode = prefs.effectiveTransitionMode().name,
            hiResOff = prefs[HiResOutputKey] == false,
            systemEffects = prefs.activeSystemEffects().map { it.name },
            skipSilence = prefs[SkipSilenceKey] ?: false,
        )
    }
}

/** Guarda o que está ligado e desliga. Os efeitos do Áudio Lab ([lab]) são desligados à parte. */
internal fun MutablePreferences.enterPureOutput(lab: AudioLabState) {
    // O app pode ter sido encerrado com a saída ativa: o que já esperava para voltar entra no registro novo.
    val current = leavePureOutput()?.giveBackTo(lab) ?: lab
    this[DeviceAudioRestoreKey] = RestoreJson.encodeToString(SilencedByOutput.of(this, current))
    this[HiResOutputKey] = true
    this[AudioNormalizationKey] = false
    this[CrossfadeEnabledKey] = false
    this[AutomixEnabledKey] = false
    this[SkipSilenceKey] = false
    this[TransitionModeKey] = TransitionMode.OFF.name
    clearSystemEffects()
}

/** Religa o que [enterPureOutput] desligou e devolve o registro, para o Áudio Lab fazer o mesmo. */
internal fun MutablePreferences.leavePureOutput(): SilencedByOutput? {
    val saved = this[DeviceAudioRestoreKey]
        ?.let { runCatching { RestoreJson.decodeFromString<SilencedByOutput>(it) }.getOrNull() }
    remove(DeviceAudioRestoreKey)
    // Com o "Áudio Puro" ligado nada volta: religar um efeito aqui desligaria o interruptor sem a pessoa pedir.
    if (saved == null || (this[PureSoundKey] ?: DefaultPureSound)) return null
    if (saved.normalization) this[AudioNormalizationKey] = true
    if (saved.skipSilence) this[SkipSilenceKey] = true
    if (saved.transitionMode != TransitionMode.OFF.name && effectiveTransitionMode() == TransitionMode.OFF) {
        this[TransitionModeKey] = saved.transitionMode
        this[CrossfadeEnabledKey] = saved.crossfade
        this[AutomixEnabledKey] = saved.automix
    }
    if (saved.hiResOff) this[HiResOutputKey] = false
    saved.systemEffects.forEach { this[booleanPreferencesKey(it)] = true }
    return saved
}
