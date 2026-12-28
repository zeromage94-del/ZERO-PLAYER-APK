package re.muwmix.yuma.playback.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary
import timber.log.Timber

/** Disponibilidade real do decoder FLAC software (FFmpeg do nextlib-media3ext). */
internal object FfmpegFlac {
    @Volatile private var cached: Boolean? = null

    fun isUsable(): Boolean {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val usable = runCatching { FfmpegLibrary.isAvailable() && FfmpegLibrary.supportsFormat(MimeTypes.AUDIO_FLAC) }
                .onFailure { Timber.tag("AudioPipelineDiag").w(it, "FFmpeg FLAC decoder unavailable") }
                .getOrDefault(false)
            Timber.tag("AudioPipelineDiag").i("FFmpeg FLAC decoder usable=%s version=%s", usable, runCatching { FfmpegLibrary.getVersion() }.getOrNull())
            cached = usable
            return usable
        }
    }
}

/**
 * Sink exclusivo do decoder software: anuncia PCM float como suportado diretamente quando a saída
 * Hi-Res/Bit-Perfect quer float, para o FFmpeg entregar 24-bit exato (mantissa float) em vez de 16-bit.
 * Não afeta o MediaCodec, que continua vendo o PrecisionSink mascarando float.
 */
@UnstableApi
internal class SoftwareDecoderSink(
    delegate: AudioSink,
    private val wantsFloat: () -> Boolean,
) : ForwardingAudioSink(delegate) {
    override fun getFormatSupport(format: Format): Int {
        if (format.pcmEncoding == C.ENCODING_PCM_FLOAT && MimeTypes.AUDIO_RAW == format.sampleMimeType && wantsFloat()) {
            return AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        }
        return super.getFormatSupport(format)
    }

    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED
}

/**
 * O FfmpegAudioRenderer é final: este wrapper captura o Format comprimido da faixa (FLAC com bits/rate)
 * em enable/replaceStream, na thread de playback, para o PassRouterSink/telemetria conhecerem a origem.
 */
@UnstableApi
internal class SourceFormatTrackingRenderer(
    renderer: Renderer,
    private val onSourceFormat: (Format?) -> Unit,
) : ForwardingRenderer(renderer) {
    override fun enable(
        configuration: RendererConfiguration,
        formats: Array<Format>,
        stream: SampleStream,
        positionUs: Long,
        joining: Boolean,
        mayRenderStartOfStream: Boolean,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        onSourceFormat(formats.firstOrNull())
        super.enable(configuration, formats, stream, positionUs, joining, mayRenderStartOfStream, startPositionUs, offsetUs, mediaPeriodId)
    }

    override fun replaceStream(
        formats: Array<Format>,
        stream: SampleStream,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        onSourceFormat(formats.firstOrNull())
        super.replaceStream(formats, stream, startPositionUs, offsetUs, mediaPeriodId)
    }
}
