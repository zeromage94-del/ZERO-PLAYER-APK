package moe.rukamori.archivetune.playback.audio

/**
 * Perfis automáticos de áudio por tipo de saída (USB DAC, Bluetooth, Fone com fio, Alto-falante).
 * Permite manter Áudio Puro automático em USB DAC e preservar o EQ/DSP personalizado em Bluetooth/Carro.
 */
enum class DeviceAudioProfileMode {
    PURE_AUDIO,
    CUSTOM_FX,
}

data class DeviceAudioProfileMap(
    val entries: Map<AudioSignalPathState.OutputDeviceKind, DeviceAudioProfileMode> = defaultMap(),
) {
    fun modeFor(kind: AudioSignalPathState.OutputDeviceKind): DeviceAudioProfileMode =
        entries[kind] ?: defaultModeFor(kind)

    fun withMode(
        kind: AudioSignalPathState.OutputDeviceKind,
        mode: DeviceAudioProfileMode,
    ): DeviceAudioProfileMap = copy(entries = entries + (kind to mode))

    fun serialize(): String =
        entries.entries.joinToString(",") { (k, v) -> "${k.name}=${v.name}" }

    companion object {
        fun defaultModeFor(kind: AudioSignalPathState.OutputDeviceKind): DeviceAudioProfileMode =
            when (kind) {
                AudioSignalPathState.OutputDeviceKind.USB_DAC -> DeviceAudioProfileMode.PURE_AUDIO
                else -> DeviceAudioProfileMode.CUSTOM_FX
            }

        fun defaultMap(): Map<AudioSignalPathState.OutputDeviceKind, DeviceAudioProfileMode> =
            AudioSignalPathState.OutputDeviceKind.entries.associateWith(::defaultModeFor)

        fun parse(raw: String?): DeviceAudioProfileMap {
            if (raw.isNullOrBlank()) return DeviceAudioProfileMap()
            val parsed = defaultMap().toMutableMap()
            raw.split(',').forEach { token ->
                val parts = token.split('=')
                if (parts.size == 2) {
                    val kind = runCatching { AudioSignalPathState.OutputDeviceKind.valueOf(parts[0].trim()) }.getOrNull()
                    val mode = runCatching { DeviceAudioProfileMode.valueOf(parts[1].trim()) }.getOrNull()
                    if (kind != null && mode != null) {
                        parsed[kind] = mode
                    }
                }
            }
            return DeviceAudioProfileMap(parsed)
        }
    }
}
