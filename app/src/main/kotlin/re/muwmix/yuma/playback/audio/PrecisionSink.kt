/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

interface StreamInspector {
    fun onSourceFormatChanged(format: Format?) {}
    fun onSinkConfigured(format: Format) {}
    fun onProcessing(resampler: SincResampler?, dithered: Boolean) {}
    /** Disparado quando hiResAllowed() muda de false -> true enquanto o decoder ainda entrega 16-bit. */
    fun onHiResReconfigureNeeded() {}
}

@UnstableApi
class PrecisionSink(
    delegate: AudioSink,
    private val outputs: AudioOutputs,
    private val inspector: StreamInspector? = null,
) : ForwardingAudioSink(delegate) {

    /** Formato do arquivo de origem (antes do decoder), para saber a profundidade real (FLAC STREAMINFO). */
    @Volatile
    var sourceFormat: Format? = null

    private var inputFormat: Format? = null
    private var bufferSize = 0
    private var outputChannels: IntArray? = null
    private var configuredAllowed = false
    private var hasConfigured = false
    private var configuredTarget: Int? = null
    private var configuredCap: Int? = null
    private var handedFormat: Format? = null

    private var processing = false
    private var outEncoding = C.ENCODING_PCM_16BIT
    private var resampler: SincResampler? = null

    private var pending: ByteBuffer? = null
    private var pendingSource: ByteBuffer? = null

    private var planes = Array(2) { FloatArray(0) }
    private var resampled = Array(2) { FloatArray(0) }
    private var out: ByteBuffer? = null
    private var dither = 0x2545F491

    // Velocidade/tom e pular silêncio só existem na cadeia 16-bit: em float o DefaultAudioSink os ignora e
    // devolve 1x ao player. Enquanto estiverem em uso, o hi-res vira 16-bit aqui, na thread de playback.
    private var tempo = PlaybackParameters.DEFAULT
    private var skipSilence = false
    private var reapplyTempo = false

    /** O delegate ainda segura o buffer original (não consumido por inteiro): não dá para trocar de formato. */
    private var inFlight = false

    private fun hiResAllowed() =
        outputs.floatAllowed &&
            !outputs.activeOutputIs16BitBluetooth &&
            tempo == PlaybackParameters.DEFAULT &&
            !skipSilence

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        tempo = playbackParameters
        if (configuredAllowed) reapplyTempo = true
        super.setPlaybackParameters(playbackParameters)
    }

    override fun getPlaybackParameters(): PlaybackParameters =
        if (reapplyTempo) tempo else super.getPlaybackParameters()

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        skipSilence = skipSilenceEnabled
        if (configuredAllowed) reapplyTempo = true
        super.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    private fun reapplyTempoIfNeeded() {
        if (!reapplyTempo) return
        reapplyTempo = false
        super.setPlaybackParameters(tempo)
        super.setSkipSilenceEnabled(skipSilence)
    }

    override fun getFormatSupport(format: Format): Int {
        // Advertising SINK_FORMAT_SUPPORTED_DIRECTLY for ENCODING_PCM_FLOAT makes MediaCodecAudioRenderer
        // request KEY_PCM_ENCODING=ENCODING_PCM_FLOAT from vendor decoders (such as Samsung c2.sec.*),
        // which can output 16-bit PCM while reporting float. Only allow it for proven >16-bit sources.
        // Float só é anunciado como direto quando o Hi-Res está liberado, a saída é estéreo e a origem
        // comprovadamente tem mais de 16 bits; o renderer ainda pede 16-bit ao decoder quando o container
        // não prova >16 bits (AudioDecoderPolicy.shouldRequestFloatForMediaCodec).
        if (format.pcmEncoding == C.ENCODING_PCM_FLOAT && MimeTypes.AUDIO_RAW == format.sampleMimeType &&
            (!hiResAllowed() || format.channelCount > 2 || !AudioDecoderPolicy.shouldRequestFloat(sourceFormat))
        ) {
            return AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING
        }
        return super.getFormatSupport(format)
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        this.inputFormat = inputFormat
        this.bufferSize = specifiedBufferSize
        this.outputChannels = outputChannels
        handedFormat = null
        hasConfigured = false
        inspector?.onSinkConfigured(inputFormat)
        applyConfiguration()
        reapplyTempoIfNeeded()
    }

    private fun applyConfiguration() {
        val format = inputFormat ?: return
        val wasConfigured = hasConfigured
        val wasAllowed = configuredAllowed
        val nowAllowed = hiResAllowed()
        configuredAllowed = nowAllowed
        configuredTarget = outputs.fixedOutputRate
        configuredCap = outputs.effectRateCap
        hasConfigured = true
        val encoding = format.pcmEncoding
        val workable = MimeTypes.AUDIO_RAW == format.sampleMimeType && encoding in Workable && format.channelCount > 0
        val hiRes = workable && Util.isEncodingHighResolutionPcm(encoding)
        val restoredHiRes = wasConfigured && !wasAllowed && nowAllowed
        if (restoredHiRes && workable && !hiRes) {
            timber.log.Timber.tag("AudioPipelineDiag").i(
                "precisionSink hiResAllowed false->true on 16-bit input (inEnc=%d rate=%dHz ch=%d); requesting clean reconfigure",
                encoding,
                format.sampleRate,
                format.channelCount,
            )
            inspector?.onHiResReconfigureNeeded()
        }
        // Hi-Res liberado (HiResOutputKey + nenhum DSP 16-bit ativo): 24/32-bit e float seguem sem truncar.
        val keepHiRes = hiRes && configuredAllowed
        val capped = configuredCap?.takeIf { format.sampleRate > it }
        val target = listOfNotNull(configuredTarget, capped).minOrNull()?.takeIf { workable && it != format.sampleRate }
        val nextResampler = target?.let {
            resampler?.takeIf { r -> r.inRate == format.sampleRate && r.outRate == it && r.channels == format.channelCount }
                ?: SincResampler.create(format.sampleRate, it, format.channelCount)
        }
        val nextEncoding = outputEncodingFor(encoding, hiRes, keepHiRes, resampling = nextResampler != null)
        val reworked = nextResampler != null || nextEncoding != encoding
        val handed = if (reworked) {
            format.buildUpon()
                .setPcmEncoding(nextEncoding)
                .setSampleRate(nextResampler?.outRate ?: format.sampleRate)
                .build()
        } else format
        inspector?.onProcessing(nextResampler, dithered = reworked && nextEncoding == C.ENCODING_PCM_16BIT)

        if (handed == handedFormat && nextResampler === resampler) return

        timber.log.Timber.tag("AudioPipelineDiag").i(
            "precisionSink inEnc=%d outEnc=%d inRate=%dHz outRate=%dHz ch=%d resampler=%s dither=%s",
            encoding,
            handed.pcmEncoding,
            format.sampleRate,
            handed.sampleRate,
            format.channelCount,
            nextResampler != null,
            reworked && nextEncoding == C.ENCODING_PCM_16BIT,
        )

        processing = reworked
        outEncoding = nextEncoding
        if (nextResampler !== resampler) nextResampler?.reset()
        resampler = nextResampler
        pending = null
        pendingSource = null
        handedFormat = handed
        if (MimeTypes.AUDIO_RAW == format.sampleMimeType) {
            outputs.prepareMixer(handed.sampleRate, outputChannels?.size ?: format.channelCount, trackEncodingFor(handed.pcmEncoding))
        }
        super.configure(handed, bufferSize, outputChannels)
    }

    // Guarda o timestamp do buffer pendente para drain consistente no handleBuffer e em playToEndOfStream.
    private var pendingPresentationTimeUs: Long = C.TIME_UNSET

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (pending == null && !inFlight && inputFormat != null &&
            (configuredAllowed != hiResAllowed() || configuredTarget != outputs.fixedOutputRate || configuredCap != outputs.effectRateCap)
        ) {
            applyConfiguration()
        }
        if (!inFlight) reapplyTempoIfNeeded()
        if (!processing) {
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount).also { inFlight = !it }
        }

        // Um buffer novo chegou com sobra do anterior ainda não aceita pelo AudioTrack: entrega a sobra
        // primeiro em vez de descartá-la (evita perder amostras e o crash de buffer do PrecisionSink).
        val existingPending = pending
        if (existingPending != null && existingPending.hasRemaining() && pendingSource !== buffer) {
            val existingPts = if (pendingPresentationTimeUs != C.TIME_UNSET) pendingPresentationTimeUs else presentationTimeUs
            if (!super.handleBuffer(existingPending, existingPts, encodedAccessUnitCount)) return false
            pending = null
            pendingSource = null
            pendingPresentationTimeUs = C.TIME_UNSET
        }

        if (pending == null || pendingSource !== buffer) {
            pending = rework(buffer, inputFormat!!)
            pendingSource = buffer
            pendingPresentationTimeUs = presentationTimeUs
        }
        val reworked = pending!!
        val done = !reworked.hasRemaining() || super.handleBuffer(reworked, pendingPresentationTimeUs, encodedAccessUnitCount)
        if (done) {
            // Contrato do AudioSink: o buffer de entrada só é consumido quando foi totalmente aceito.
            buffer.position(buffer.limit())
            pending = null
            pendingSource = null
            pendingPresentationTimeUs = C.TIME_UNSET
        }
        return done
    }

    override fun playToEndOfStream() {
        pending?.let { reworked ->
            val drainPts = pendingPresentationTimeUs
            if (!reworked.hasRemaining() || (drainPts != C.TIME_UNSET && super.handleBuffer(reworked, drainPts, 1))) {
                pending = null
                pendingSource = null
                pendingPresentationTimeUs = C.TIME_UNSET
            } else if (drainPts == C.TIME_UNSET) {
                pending = null
                pendingSource = null
            } else {
                return
            }
        }
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean = pending == null && super.isEnded()

    override fun flush() {
        inFlight = false
        pending = null
        pendingSource = null
        pendingPresentationTimeUs = C.TIME_UNSET
        resampler?.reset()
        super.flush()
    }

    override fun reset() {
        inFlight = false
        hasConfigured = false
        pendingPresentationTimeUs = C.TIME_UNSET
        inputFormat = null
        handedFormat = null
        pending = null
        pendingSource = null
        resampler?.reset()
        super.reset()
    }

    private fun rework(source: ByteBuffer, format: Format): ByteBuffer {
        val channels = format.channelCount
        val input = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frameBytes = bytesPerSample(format.pcmEncoding) * channels
        val frames = input.remaining() / frameBytes
        ensurePlanes(channels, frames)
        readPlanes(input, format.pcmEncoding, channels, frames)

        val r = resampler
        var data = planes
        var count = frames
        if (r != null) {
            ensureResampled(channels, r.maxOutputFrames(frames))
            count = r.process(planes, frames, resampled)
            data = resampled
        }

        val bytes = count * channels * if (outEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val target = out?.takeIf { it.capacity() >= bytes }
            ?: ByteBuffer.allocateDirect(bytes + bytes / 4).order(ByteOrder.LITTLE_ENDIAN).also { out = it }
        target.clear()
        if (outEncoding == C.ENCODING_PCM_FLOAT) {
            for (i in 0 until count) for (c in 0 until channels) target.putFloat(clampFloat(data[c][i]))
        } else {
            for (i in 0 until count) for (c in 0 until channels) target.putShort(ditherTo16(data[c][i]))
        }
        target.flip()
        return target
    }

    private fun readPlanes(input: ByteBuffer, encoding: Int, channels: Int, frames: Int) {
        val start = input.position()
        when (encoding) {
            C.ENCODING_PCM_16BIT -> for (i in 0 until frames) for (c in 0 until channels) {
                planes[c][i] = input.getShort(start + (i * channels + c) * 2) / 32768f
            }
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> for (i in 0 until frames) for (c in 0 until channels) {
                planes[c][i] = java.lang.Short.reverseBytes(input.getShort(start + (i * channels + c) * 2)) / 32768f
            }
            C.ENCODING_PCM_24BIT -> for (i in 0 until frames) for (c in 0 until channels) {
                val at = start + (i * channels + c) * 3
                val value = (input.get(at).toInt() and 0xFF) or ((input.get(at + 1).toInt() and 0xFF) shl 8) or (input.get(at + 2).toInt() shl 16)
                planes[c][i] = value / 8388608f
            }
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> for (i in 0 until frames) for (c in 0 until channels) {
                val at = start + (i * channels + c) * 3
                val value = (input.get(at).toInt() shl 16) or ((input.get(at + 1).toInt() and 0xFF) shl 8) or (input.get(at + 2).toInt() and 0xFF)
                planes[c][i] = value / 8388608f
            }
            C.ENCODING_PCM_32BIT -> for (i in 0 until frames) for (c in 0 until channels) {
                planes[c][i] = (input.getInt(start + (i * channels + c) * 4) / 2147483648.0).toFloat()
            }
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> for (i in 0 until frames) for (c in 0 until channels) {
                planes[c][i] = (Integer.reverseBytes(input.getInt(start + (i * channels + c) * 4)) / 2147483648.0).toFloat()
            }
            else -> for (i in 0 until frames) for (c in 0 until channels) {
                planes[c][i] = input.getFloat(start + (i * channels + c) * 4)
            }
        }
    }

    private fun clampFloat(sample: Float): Float = when {
        !sample.isFinite() -> 0f
        sample > 1f -> 1f
        sample < -1f -> -1f
        else -> sample
    }

    private fun ditherTo16(sample: Float): Short {
        dither = dither xor (dither shl 13)
        dither = dither xor (dither ushr 17)
        dither = dither xor (dither shl 5)
        val a = (dither and 0xFFFF) / 65536f
        val b = ((dither ushr 16) and 0xFFFF) / 65536f
        return quantize16(sample, a - b)
    }

    private fun ensurePlanes(channels: Int, frames: Int) {
        if (planes.size != channels || planes[0].size < frames) planes = Array(channels) { FloatArray(frames + frames / 4) }
    }

    private fun ensureResampled(channels: Int, frames: Int) {
        if (resampled.size != channels || resampled[0].size < frames) resampled = Array(channels) { FloatArray(frames + frames / 4) }
    }

    internal companion object {
        /** Encodings entregues ao delegate sem conversão quando Hi-Res está liberado (little-endian). */
        private val HiResPassthrough = setOf(C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)

        internal fun outputEncodingFor(encoding: Int, hiRes: Boolean, keepHiRes: Boolean, resampling: Boolean): Int = when {
            !hiRes && !resampling -> encoding
            keepHiRes && !resampling && encoding in HiResPassthrough -> encoding
            keepHiRes -> C.ENCODING_PCM_FLOAT
            else -> C.ENCODING_PCM_16BIT
        }

        /**
         * Encoding que o DefaultAudioSink (float output ligado) realmente escreve no AudioTrack:
         * PCM hi-res (24/32-bit/float) vira PCM_FLOAT; 16-bit segue 16-bit. O mixer BIT_PERFECT do
         * Android 14+ exige formato idêntico ao do AudioTrack, então é este valor que o UsbMixer deve casar.
         */
        internal fun trackEncodingFor(handedEncoding: Int): Int =
            if (Util.isEncodingHighResolutionPcm(handedEncoding)) C.ENCODING_PCM_FLOAT else handedEncoding

        /**
         * Quantiza para 16-bit com TPDF dither ([tpdf] em -1..1 LSB). Faixa [-1, 1] 100% linear:
         * sem soft-clip/tanh; só overshoots > 1.0 (DSP/resampling) são limitados.
         */
        internal fun quantize16(sample: Float, tpdf: Float): Short {
            val clamped = if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
            val value = (clamped * 32768f + tpdf).roundToInt()
            return value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val Workable = setOf(
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
            C.ENCODING_PCM_FLOAT,
        )

        fun bytesPerSample(encoding: Int): Int = when (encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            else -> 4
        }
    }
}
