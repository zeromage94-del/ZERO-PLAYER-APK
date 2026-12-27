package re.muwmix.yuma.ui.state

import androidx.compose.runtime.Immutable
import re.muwmix.yuma.playback.audio.AudioSignalPathState
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.audioQualityOf

/** De onde a faixa toca, para a linha do sinal. */
enum class SignalOrigin { UNKNOWN, STREAM, OFFLINE, YOUTUBE, FLAC_UNAVAILABLE }

/** O que o player e o mini-player mostram do caminho do sinal; o resto fica no painel completo. */
@Immutable
data class SignalSummary(
    val quality: AudioQuality? = null,
    val origin: SignalOrigin = SignalOrigin.UNKNOWN,
    val output: AudioSignalPathState.OutputDeviceKind = AudioSignalPathState.OutputDeviceKind.SPEAKER,
    /** Algum efeito mexe no som agora: "Som puro" não pode aparecer. */
    val isProcessed: Boolean = false,
)

internal fun signalSummaryOf(
    path: AudioSignalPathState,
    sourceLabel: String,
): SignalSummary =
    SignalSummary(
        quality = audioQualityOf(path.source),
        origin = signalOriginOf(sourceLabel),
        output = path.output.deviceKind,
        isProcessed = path.dsp.activeProcessors.isNotEmpty(),
    )

internal fun signalOriginOf(sourceLabel: String): SignalOrigin =
    when {
        sourceLabel.isBlank() -> SignalOrigin.UNKNOWN
        sourceLabel.endsWith("Offline") -> SignalOrigin.OFFLINE
        sourceLabel == "YouTube" -> SignalOrigin.YOUTUBE
        sourceLabel.startsWith("YouTube") -> SignalOrigin.FLAC_UNAVAILABLE
        else -> SignalOrigin.STREAM
    }
