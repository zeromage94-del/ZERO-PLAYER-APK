package moe.rukamori.archivetune.playback.audio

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
    ): AudioSignalPathSnapshot {
        val codecName = when {
            sourceMime == null -> "Aguardando faixa"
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
            "DSP / Equalizador ativo"
        } else {
            "Áudio Puro (Bypass DSP)"
        }

        val btCodecLabel = when (bluetoothState) {
            is BluetoothCodecWatcher.State.Known -> bluetoothState.codec.name
            is BluetoothCodecWatcher.State.LeAudio -> "LE Audio"
            else -> null
        }

        val effectiveOutputRate = mixer?.sampleRate?.takeIf { it > 0 }
            ?: activeDevice?.maxSampleRate?.takeIf { it > 0 }
            ?: systemMixerRateHz

        val outputDeviceName = activeDevice?.name?.takeIf { it.isNotBlank() } ?: "Alto-falante do aparelho"
        val kindTag = when (activeDevice?.kind) {
            AudioOutputs.Kind.USB -> "USB DAC"
            AudioOutputs.Kind.BLUETOOTH -> btCodecLabel?.let { "Bluetooth ($it)" } ?: "Bluetooth"
            AudioOutputs.Kind.WIRED -> "Cabo P2"
            AudioOutputs.Kind.HDMI -> "HDMI"
            else -> "Interno"
        }
        val outputRateText = effectiveOutputRate?.let { formatRate(it) }
        val bitPerfectTag = if (mixer?.bitPerfect == true && !dspActive) "Bit-Exact" else null
        val outputLabel = listOfNotNull("$outputDeviceName [$kindTag]", outputRateText, bitPerfectTag).joinToString(" · ")

        val resampleWarning = when {
            sourceSampleRateHz == null || sourceSampleRateHz <= 0 -> null
            mixer?.bitPerfect == true && !dspActive -> null
            effectiveOutputRate != null && effectiveOutputRate != sourceSampleRateHz ->
                "Mixer Android reamostrando de ${formatRate(sourceSampleRateHz)} para ${formatRate(effectiveOutputRate)}"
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
