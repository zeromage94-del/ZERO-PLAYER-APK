/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio

import androidx.compose.runtime.Immutable
import re.muwmix.yuma.playback.audio.pass.AudioPass

@Immutable
data class AudioSignalPathState(
    val source: SourceStage = SourceStage(),
    val decoder: DecoderStage = DecoderStage(),
    val resampler: ResamplerStage = ResamplerStage(),
    val dsp: DspStage = DspStage(),
    val output: OutputDeviceStage = OutputDeviceStage(),
) {
    @Immutable
    data class SourceStage(
        val codec: String = "",
        val mimeType: String = "",
        val bitrateBps: Int = 0,
        val sampleRateHz: Int = 0,
        val bitsPerSample: Int = 0,
        val channels: Int = 0,
        val isLossless: Boolean = false,
    )

    @Immutable
    data class DecoderStage(
        val sampleRateHz: Int = 0,
        val bitDepth: Int = 0,
        val isFloat: Boolean = false,
        val channels: Int = 0,
    )

    enum class ResamplerType {
        NONE,
        SINC,
        ANDROID_MIXER,
    }

    @Immutable
    data class ResamplerStage(
        val isActive: Boolean = false,
        val inputSampleRateHz: Int = 0,
        val outputSampleRateHz: Int = 0,
        val resamplerType: ResamplerType = ResamplerType.NONE,
        val isDithered: Boolean = false,
        val isFloatOutput: Boolean = false,
    )

    enum class DspProcessor {
        CUSTOM_EQ,
        SPATIAL,
        REVERB,
        LOUDNESS,
        EIGHT_D,
        CROSSMIX,
        NORMALIZATION,

        /** Equalizador do menu do player: efeitos do Android sobre a sessão de áudio. */
        SYSTEM_EFFECTS,
    }

    @Immutable
    data class DspStage(
        val activeProcessors: List<DspProcessor> = emptyList(),
        val isBitPerfect: Boolean = true,
    )

    enum class OutputDeviceKind {
        USB_DAC,
        WIRED,
        BLUETOOTH,
        SPEAKER,
        HDMI,
    }

    @Immutable
    data class OutputDeviceStage(
        val deviceName: String = "",
        val deviceKind: OutputDeviceKind = OutputDeviceKind.SPEAKER,
        val passStatus: AudioPass.Status = AudioPass.Status.Off,
        val sampleRateHz: Int = 0,
        val bitDepth: Int = 0,
        val isFloat: Boolean = false,
        val isBitPerfect: Boolean = false,
    )
}

internal fun outputDeviceKindOf(kind: AudioOutputs.Kind?): AudioSignalPathState.OutputDeviceKind = when (kind) {
    AudioOutputs.Kind.USB -> AudioSignalPathState.OutputDeviceKind.USB_DAC
    AudioOutputs.Kind.WIRED -> AudioSignalPathState.OutputDeviceKind.WIRED
    AudioOutputs.Kind.BLUETOOTH -> AudioSignalPathState.OutputDeviceKind.BLUETOOTH
    AudioOutputs.Kind.HDMI -> AudioSignalPathState.OutputDeviceKind.HDMI
    AudioOutputs.Kind.PHONE, null -> AudioSignalPathState.OutputDeviceKind.SPEAKER
}

/**
 * O que chega ao DAC são os bits da música? A saída exclusiva confere sozinha ([AudioPass.Status.Playing.exact]).
 * No mixer bit-perfect do Android vale só se o app não mexeu no som antes: efeito, normalização, reamostragem,
 * passagem para 16 bits ou volume do player.
 */
internal fun isOutputBitPerfect(
    passStatus: AudioPass.Status,
    mixerBitPerfect: Boolean,
    processorsActive: Boolean,
    reworked: Boolean,
    playerVolume: Float,
): Boolean =
    if (passStatus is AudioPass.Status.Playing) {
        passStatus.exact
    } else {
        mixerBitPerfect && !processorsActive && !reworked && playerVolume >= 0.999f
    }

/** Taxa e profundidade na saída são conhecidas ou seriam só uma cópia das da música? */
internal fun isOutputSignalKnown(
    passStatus: AudioPass.Status,
    hasDacMixer: Boolean,
    activeKind: AudioOutputs.Kind?,
): Boolean =
    passStatus is AudioPass.Status.Playing || hasDacMixer || activeKind == null || activeKind == AudioOutputs.Kind.PHONE

/**
 * Taxa do mixer do sistema quando o som sai pelo próprio telefone: o Android converte para ela o que o app envia.
 * A propriedade do sistema descreve só essa saída, então com fio, USB e Bluetooth a taxa fica sem palpite.
 */
internal fun phoneMixerRate(
    activeKind: AudioOutputs.Kind?,
    systemMixerRate: Int?,
): Int? = systemMixerRate?.takeIf { it > 0 && (activeKind == null || activeKind == AudioOutputs.Kind.PHONE) }
