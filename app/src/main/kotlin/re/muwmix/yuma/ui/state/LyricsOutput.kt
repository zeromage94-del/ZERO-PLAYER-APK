package re.muwmix.yuma.ui.state

import android.content.SharedPreferences
import re.muwmix.yuma.playback.audio.AudioOutputs

/** Para onde a música está saindo, do ponto de vista do atraso da letra. */
data class LyricsOutput(
    val kind: AudioOutputs.Kind = AudioOutputs.Kind.PHONE,
    /** Nome do próprio aparelho (Bluetooth, USB, HDMI); vazio no alto-falante e no cabo. */
    val name: String = "",
) {
    val key: String get() = if (name.isBlank()) kind.name else "${kind.name}:$name"

    companion object {
        fun of(devices: List<AudioOutputs.Device>): LyricsOutput =
            devices.firstOrNull { it.isActive }
                ?.let { LyricsOutput(it.kind, it.name) }
                ?: LyricsOutput()
    }
}

/** Atraso da letra salvo por saída: cada fone Bluetooth guarda o seu. */
class LyricsOutputDelays(private val prefs: SharedPreferences?) {
    operator fun get(output: LyricsOutput): Int = prefs?.getInt(output.key, 0) ?: 0

    operator fun set(output: LyricsOutput, offsetMs: Int) {
        prefs?.edit()?.apply {
            if (offsetMs == 0) remove(output.key) else putInt(output.key, offsetMs)
            apply()
        }
    }

    companion object {
        const val PREFS_NAME = "lyrics_output_delays"
    }
}
