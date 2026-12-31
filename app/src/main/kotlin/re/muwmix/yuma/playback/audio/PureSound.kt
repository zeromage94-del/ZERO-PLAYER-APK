package re.muwmix.yuma.playback.audio

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.AudioQualityKey
import re.muwmix.yuma.constants.CarEqAutoEnabledKey
import re.muwmix.yuma.constants.DefaultHiResOutput
import re.muwmix.yuma.constants.DefaultPureSound
import re.muwmix.yuma.constants.EqualizerBassBoostEnabledKey
import re.muwmix.yuma.constants.EqualizerEnabledKey
import re.muwmix.yuma.constants.EqualizerOutputGainEnabledKey
import re.muwmix.yuma.constants.EqualizerVirtualizerEnabledKey
import re.muwmix.yuma.constants.HiResOutputKey
import re.muwmix.yuma.constants.LowDataModeKey
import re.muwmix.yuma.constants.PureSoundAppliedKey
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.playback.audio.pass.LabSound
import re.muwmix.yuma.playback.audio.pass.PassBlocker
import re.muwmix.yuma.playback.audio.pass.clearPassBlockers
import re.muwmix.yuma.playback.audio.pass.passBlockersOf

/**
 * "Som puro": a música sai como veio da fonte.
 *
 * Desliga tudo o que altera o som (os dois equalizadores, efeitos do Audio Lab, normalização de volume,
 * pular silêncio, transições/automix com ajuste de andamento) e o modo de economia de dados, que
 * troca o stream por um de bitrate baixo. A velocidade e o tom voltam a 1x. A qualidade fica na
 * máxima disponível. Nada da fonte é alterado.
 */
object PureSound {
    /** O que impede o som puro (o volume do próprio app não conta: é só o volume). */
    fun blockers(prefs: Preferences, lab: LabSound): Set<PassBlocker> =
        passBlockersOf(prefs, lab, playerVolume = 1f)

    /** O usuário escolheu um efeito (ou economia de dados) depois de ligar o som puro. */
    fun brokenBy(prefs: Preferences, lab: LabSound): Boolean =
        blockers(prefs, lab).isNotEmpty() || prefs.activeSystemEffects().isNotEmpty() || (prefs[LowDataModeKey] ?: false)

    /** Conectar um fone ou carro pode aplicar uma curva sozinho? Nunca com o som puro ligado. */
    fun autoEqAllowed(prefs: Preferences): Boolean =
        (prefs[CarEqAutoEnabledKey] ?: true) && !(prefs[PureSoundKey] ?: DefaultPureSound)

    /** Bloqueios cujo processamento só existe em PCM 16-bit (ficariam inativos em float). */
    internal val HiResIncompatibleBlockers = setOf(
        PassBlocker.EQUALIZER,
        PassBlocker.AUDIO_FX,
        PassBlocker.TRANSITIONS,
        PassBlocker.SILENCE_OR_HAPTICS,
    )

    /**
     * 24/32-bit pode chegar ao AudioTrack sem truncar? Só quando nada que exige PCM 16-bit está ativo:
     * em float o DefaultAudioSink ignora os AudioProcessors. Velocidade/tom são tratados no [PrecisionSink].
     * [labBypassed]: com o Áudio Lab em bypass, EQ/efeitos configurados não processam o áudio.
     */
    fun hiResAllowed(prefs: Preferences, lab: LabSound, labBypassed: Boolean): Boolean {
        val active = blockers(prefs, lab) -
            if (labBypassed) setOf(PassBlocker.EQUALIZER, PassBlocker.AUDIO_FX) else emptySet()
        return (prefs[HiResOutputKey] ?: DefaultHiResOutput) && active.none { it in HiResIncompatibleBlockers }
    }
}

private val SystemEffectKeys = listOf(
    EqualizerEnabledKey,
    EqualizerBassBoostEnabledKey,
    EqualizerVirtualizerEnabledKey,
    EqualizerOutputGainEnabledKey,
)

/** Equalizador, graves, virtualizador e ganho do menu do player: efeitos do Android, fora do Áudio Lab. */
internal fun Preferences.activeSystemEffects(): List<Preferences.Key<Boolean>> = SystemEffectKeys.filter { this[it] == true }

internal fun MutablePreferences.clearSystemEffects() = SystemEffectKeys.forEach { this[it] = false }

/** Aplica o som puro nas preferências (os efeitos do Audio Lab são desligados à parte). */
fun MutablePreferences.applyPureSound() {
    clearPassBlockers()
    clearSystemEffects()
    this[LowDataModeKey] = false
    this[AudioQualityKey] = AudioQuality.HIGHEST.name
    this[HiResOutputKey] = true
    this[PureSoundKey] = true
    this[PureSoundAppliedKey] = true
}
