package re.muwmix.yuma.playback.audio

import android.content.Context
import re.muwmix.yuma.R

/**
 * Modelo puro de diagnóstico real da cadeia de sinal de áudio (Fonte -> Processamento -> Saída).
 * Nunca inventa taxas ou declara bit-perfect quando o mixer do Android está reamostrando.
 */
data class AudioSignalPathSnapshot(
    val sourceLabel: String,
    val processingLabel: String,
    val outputLabel: String,
    val resampleWarning: String?,
    val isPureBypass: Boolean,
)

data class AudioRouteLabels(
    val waitingForTrack: String = "Aguardando faixa",
    val dspActive: String = "DSP / Equalizador ativo",
    val pureBypass: String = "Áudio Puro (Bypass DSP)",
    val deviceSpeaker: String = "Alto-falante do aparelho",
    val wiredKind: String = "Cabo P2",
    val internalKind: String = "Interno",
    val formatResampleWarning: (sourceRate: String, outputRate: String) -> String = { from, to ->
        "Mixer Android reamostrando de $from para $to"
    },
) {
    companion object {
        val Default = AudioRouteLabels()

        fun from(context: Context): AudioRouteLabels =
            AudioRouteLabels(
                waitingForTrack = context.getString(R.string.audio_route_waiting),
                dspActive = context.getString(R.string.audio_route_dsp_active),
                pureBypass = context.getString(R.string.audio_route_pure_bypass),
                deviceSpeaker = context.getString(R.string.audio_route_device_speaker),
                wiredKind = context.getString(R.string.audio_route_kind_wired),
                internalKind = context.getString(R.string.audio_route_kind_internal),
                formatResampleWarning = { from, to ->
                    context.getString(R.string.audio_route_resample_warning, from, to)
                },
            )
    }
}

object AudioRouteDiagnostics {
    fun buildSnapshot(
        sourceMime: String?,
        sourceSampleRateHz: Int?,
        sourceBitDepth: Int?,
        dspActive: Boolean,
        activeDevice: AudioOutputs.Device?,
        mixer: AudioOutputs.Mixer?,
        bluetoothState: BluetoothCodecWatcher.State,
        systemMixerRateHz: Int? = 48_000,
        labels: AudioRouteLabels = AudioRouteLabels.Default,
    ): AudioSignalPathSnapshot {
        val codecName = when {
            sourceMime == null -> labels.waitingForTrack
            sourceMime.contains("flac", ignoreCase = true) -> "FLAC"
            sourceMime.contains("mpeg", ignoreCase = true) || sourceMime.contains("mp3", ignoreCase = true) -> "MP3"
            sourceMime.contains("opus", ignoreCase = true) -> "Opus"
            sourceMime.contains("mp4a", ignoreCase = true) || sourceMime.contains("aac", ignoreCase = true) -> "AAC"
            else -> sourceMime.substringAfter('/').uppercase()
        }
        val srText = sourceSampleRateHz?.takeIf { it > 0 }?.let { formatRate(it) }
        val bitText = sourceBitDepth?.takeIf { it > 0 }?.let { "${it}-bit" }
        val sourceLabel = listOfNotNull(codecName, bitText, srText).joinToString(" · ")

        val processingLabel = if (dspActive) {
            labels.dspActive
        } else {
            labels.pureBypass
        }

        val btCodecLabel = when (bluetoothState) {
            is BluetoothCodecWatcher.State.Known -> bluetoothState.codec.name
            is BluetoothCodecWatcher.State.LeAudio -> "LE Audio"
            else -> null
        }

        val btCodecRate = (bluetoothState as? BluetoothCodecWatcher.State.Known)?.codec?.sampleRate?.takeIf { it > 0 }
        val effectiveOutputRate = mixer?.sampleRate?.takeIf { it > 0 }
            ?: if (activeDevice?.kind == AudioOutputs.Kind.BLUETOOTH) {
                btCodecRate ?: activeDevice.maxSampleRate?.takeIf { it > 0 }
            } else {
                activeDevice?.maxSampleRate?.takeIf { it > 0 }
            }
            ?: systemMixerRateHz

        val outputDeviceName = activeDevice?.name?.takeIf { it.isNotBlank() } ?: labels.deviceSpeaker
        val kindTag = when (activeDevice?.kind) {
            AudioOutputs.Kind.USB -> "USB DAC"
            AudioOutputs.Kind.BLUETOOTH -> btCodecLabel?.let { "Bluetooth ($it)" } ?: "Bluetooth"
            AudioOutputs.Kind.WIRED -> labels.wiredKind
            AudioOutputs.Kind.HDMI -> "HDMI"
            else -> labels.internalKind
        }
        val outputRateText = effectiveOutputRate?.let { formatRate(it) }
        val bitPerfectTag = if (mixer?.bitPerfect == true && !dspActive) "Bit-Exact" else null
        val outputLabel = listOfNotNull("$outputDeviceName [$kindTag]", outputRateText, bitPerfectTag).joinToString(" · ")

        val resampleWarning = when {
            sourceSampleRateHz == null || sourceSampleRateHz <= 0 -> null
            mixer?.bitPerfect == true && !dspActive -> null
            effectiveOutputRate != null && effectiveOutputRate != sourceSampleRateHz ->
                labels.formatResampleWarning(formatRate(sourceSampleRateHz), formatRate(effectiveOutputRate))
            else -> null
        }

        return AudioSignalPathSnapshot(
            sourceLabel = sourceLabel,
            processingLabel = processingLabel,
            outputLabel = outputLabel,
            resampleWarning = resampleWarning,
            isPureBypass = !dspActive,
        )
    }

    private fun formatRate(hz: Int): String =
        if (hz % 1000 == 0) "${hz / 1000} kHz" else "${"%.1f".format(java.util.Locale.US, hz / 1000.0)} kHz"
}
