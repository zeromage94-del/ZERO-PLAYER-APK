package moe.rukamori.archivetune.playback.audio

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.AutomixEnabledKey
import moe.rukamori.archivetune.constants.DefaultHiResOutput
import moe.rukamori.archivetune.constants.HiResOutputKey
import moe.rukamori.archivetune.constants.LowDataModeKey
import moe.rukamori.archivetune.constants.PureSoundAppliedKey
import moe.rukamori.archivetune.constants.PureSoundKey
import moe.rukamori.archivetune.constants.TransitionMode
import moe.rukamori.archivetune.constants.TransitionModeKey
import moe.rukamori.archivetune.playback.audio.pass.LabSound
import moe.rukamori.archivetune.playback.audio.pass.PassBlocker
import moe.rukamori.archivetune.playback.audio.pass.clearPassBlockers
import moe.rukamori.archivetune.playback.audio.pass.passBlockersOf

/**
 * "Som puro": a música sai como veio da fonte.
 *
 * Desliga tudo o que altera o som (equalizador, efeitos do Audio Lab, normalização de volume,
 * pular silêncio, transições/automix com ajuste de andamento) e o modo de economia de dados, que
 * troca o stream por um de bitrate baixo. A velocidade e o tom voltam a 1x. A qualidade fica na
 * máxima disponível. Nada da fonte é alterado.
 */
object PureSound {
    /** O que impede o som puro (o volume do próprio app não conta: é só o volume). */
    fun blockers(prefs: Preferences, lab: LabSound): Set<PassBlocker> =
        passBlockersOf(prefs, lab, playerVolume = 1f) +
            buildSet {
                val mode = prefs[TransitionModeKey]?.let { runCatching { TransitionMode.valueOf(it) }.getOrNull() } ?: TransitionMode.OFF
                if (mode != TransitionMode.OFF || prefs[AutomixEnabledKey] == true) add(PassBlocker.TRANSITIONS)
            }

    /** O usuário escolheu um efeito (ou economia de dados) depois de ligar o som puro. */
    fun brokenBy(prefs: Preferences, lab: LabSound): Boolean =
        blockers(prefs, lab).isNotEmpty() || (prefs[LowDataModeKey] ?: false)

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

/** Aplica o som puro nas preferências (os efeitos do Audio Lab são desligados à parte). */
fun MutablePreferences.applyPureSound() {
    clearPassBlockers()
    this[TransitionModeKey] = TransitionMode.OFF.name
    this[AutomixEnabledKey] = false
    this[LowDataModeKey] = false
    this[AudioQualityKey] = AudioQuality.HIGHEST.name
    this[HiResOutputKey] = true
    this[PureSoundKey] = true
    this[PureSoundAppliedKey] = true
}
