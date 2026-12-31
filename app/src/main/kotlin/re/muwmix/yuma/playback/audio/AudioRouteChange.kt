/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio

import re.muwmix.yuma.playback.EqSettings
import java.util.WeakHashMap

/**
 * Lembra a saída preferida já entregue a cada player. Repetir `setPreferredAudioDevice` com o mesmo valor
 * mexe no AudioTrack no meio da troca de saída; um player novo nasce sem preferência (null).
 */
internal class PreferredDeviceGate<P : Any> {
    private val applied = WeakHashMap<P, Int>()

    /** true quando [deviceId] difere do que [player] já tem; registra o novo valor. */
    fun shouldApply(
        player: P,
        deviceId: Int?,
    ): Boolean {
        if (applied[player] == deviceId) return false
        if (deviceId == null) applied.remove(player) else applied[player] = deviceId
        return true
    }
}

/** Algum efeito do Android está processando o som? Com todos desligados não há o que religar. */
internal fun EqSettings.hasActiveEffect(): Boolean =
    enabled || bassBoostEnabled || virtualizerEnabled || outputGainEnabled

/**
 * Os efeitos do Android são religados depois de uma troca de saída só quando estão em uso: sem efeito,
 * no Áudio Puro ou com o equalizador interno (que roda dentro do player), a troca não mexe em nada.
 */
internal fun shouldRebindEffectsAfterRouteChange(
    sessionOpened: Boolean,
    pureSound: Boolean,
    internalEqualizerActive: Boolean,
    settings: EqSettings,
): Boolean = sessionOpened && !pureSound && !internalEqualizerActive && settings.hasActiveEffect()

/**
 * Taxa fixa pedida ao [PrecisionSink] pelo reamostrador. No Bluetooth, quando a taxa negociada pelo
 * codec A2DP é conhecida (ex.: 44,1 kHz em AAC/SBC), alinha diretamente a ela para evitar dupla
 * reamostragem (44,1 → 48 → 44,1); sem essa informação, mantém a taxa em uso.
 * USB e HDMI nunca recebem taxa fixa (caminho bit-perfect).
 */
internal fun fixedRateFor(
    kind: AudioOutputs.Kind?,
    resampler: Boolean,
    systemRate: Int?,
    current: Int?,
    bluetoothCodecRate: Int? = null,
): Int? =
    when {
        !resampler -> null
        kind == AudioOutputs.Kind.PHONE || kind == AudioOutputs.Kind.WIRED -> systemRate
        kind == AudioOutputs.Kind.BLUETOOTH -> bluetoothCodecRate?.takeIf { it > 0 } ?: current
        else -> null
    }
