package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import moe.rukamori.archivetune.audiodsp.DjFilterAudioProcessor
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.playback.audio.AudioOutputs
import moe.rukamori.archivetune.playback.audio.PrecisionSink
import moe.rukamori.archivetune.playback.audio.calculateAudioNormalizationFactor
import moe.rukamori.archivetune.playback.audio.pass.AudioPass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Regression suite for P0 audio engine recovery (distorted/clipped/2x-sped-up audio caused by
 * forcing KEY_PCM_ENCODING=ENCODING_PCM_FLOAT onto vendor MediaCodec decoders and bypassing
 * bit-exact PCM pass-through).
 */
@OptIn(UnstableApi::class)
class AudioPipelineRecoveryTest {

    private fun pcmFormat(encoding: Int, sampleRate: Int = 44_100, channels: Int = 2): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelCount(channels)
            .build()

    @Test
    fun precisionSink_neverAdvertisesDirectFloatSupport_preventingMediaCodecFloatForce() {
        val delegate = mockk<AudioSink>(relaxed = true)
        every { delegate.getFormatSupport(any()) } returns AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY

        val outputs = mockk<AudioOutputs>(relaxed = true)
        // Even if floatAllowed were ever flipped to true, PrecisionSink must never advertise
        // SINK_FORMAT_SUPPORTED_DIRECTLY for ENCODING_PCM_FLOAT on the standard mixer path.
        every { outputs.floatAllowed } returns true
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        val sink = PrecisionSink(delegate, outputs)
        val support = sink.getFormatSupport(pcmFormat(C.ENCODING_PCM_FLOAT, sampleRate = 48_000, channels = 2))

        assertNotEquals(
            "PrecisionSink must NOT return SINK_FORMAT_SUPPORTED_DIRECTLY for PCM_FLOAT (triggers MediaCodec KEY_PCM_ENCODING=4 bug)",
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            support,
        )
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING, support)
    }

    @Test
    fun precisionSink_16BitPurePassThrough_isBitExactWithZeroDcAndExactFrameCount() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val configuredFormat = slot<Format>()
        val capturedBuffers = mutableListOf<ByteArray>()

        every { delegate.configure(capture(configuredFormat), any(), any()) } returns Unit
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            val buf = firstArg<ByteBuffer>()
            val copy = ByteArray(buf.remaining())
            buf.get(copy)
            capturedBuffers += copy
            true
        }

        val outputs = mockk<AudioOutputs>(relaxed = true)
        every { outputs.floatAllowed } returns false
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        val sink = PrecisionSink(delegate, outputs)
        val inputFmt = pcmFormat(C.ENCODING_PCM_16BIT, sampleRate = 44_100, channels = 2)
        sink.configure(inputFmt, 0, null)

        assertEquals(C.ENCODING_PCM_16BIT, configuredFormat.captured.pcmEncoding)
        assertEquals(44_100, configuredFormat.captured.sampleRate)
        assertEquals(2, configuredFormat.captured.channelCount)

        val frames = 4_096
        val input = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        val expected = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val l = (sin(2.0 * PI * 440.0 * i / 44_100.0) * 16_384.0).toInt().toShort()
            val r = (sin(2.0 * PI * 880.0 * i / 44_100.0) * 16_384.0).toInt().toShort()
            expected[i * 2] = l
            expected[i * 2 + 1] = r
            input.putShort(l)
            input.putShort(r)
        }
        input.flip()

        assertTrue(sink.handleBuffer(input, 0L, 1))
        assertEquals(1, capturedBuffers.size)
        assertEquals(frames * 4, capturedBuffers[0].size)

        val outBuf = ByteBuffer.wrap(capturedBuffers[0]).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0.0
        for (idx in expected.indices) {
            val actual = outBuf.short
            assertEquals("16-bit pass-through must be bit-exact at sample $idx", expected[idx], actual)
            sum += actual / 32768.0
        }
        assertTrue("DC offset must remain ~0", abs(sum / expected.size) < 1e-3)
    }

    @Test
    fun precisionSink_24BitHiResAllowed_passesThroughWithoutTruncation() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val configuredFormat = slot<Format>()
        every { delegate.configure(capture(configuredFormat), any(), any()) } returns Unit
        val outputs = mockk<AudioOutputs>(relaxed = true)
        every { outputs.floatAllowed } returns true
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        PrecisionSink(delegate, outputs).configure(pcmFormat(C.ENCODING_PCM_24BIT, sampleRate = 96_000, channels = 2), 0, null)

        assertEquals(C.ENCODING_PCM_24BIT, configuredFormat.captured.pcmEncoding)
        assertEquals(96_000, configuredFormat.captured.sampleRate)
    }

    @Test
    fun precisionSink_speedChangeMidTrack_waitsForBufferThenSwitchesTo16BitAndKeepsSpeed() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val encodings = mutableListOf<Int>()
        every { delegate.configure(any(), any(), any()) } answers { encodings += firstArg<Format>().pcmEncoding }
        every { delegate.playbackParameters } returns PlaybackParameters.DEFAULT
        val outputs = mockk<AudioOutputs>(relaxed = true)
        every { outputs.floatAllowed } returns true
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null
        val sink = PrecisionSink(delegate, outputs)
        val speed = PlaybackParameters(0.5f)
        sink.configure(pcmFormat(C.ENCODING_PCM_FLOAT, sampleRate = 96_000, channels = 2), 0, null)

        // o delegate ainda segura o primeiro buffer: trocar o formato agora quebraria o contrato dele
        val first = ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN)
        every { delegate.handleBuffer(any(), any(), any()) } returns false
        sink.handleBuffer(first, 0, 1)
        sink.setPlaybackParameters(speed)
        sink.handleBuffer(first, 0, 1)
        assertEquals(listOf(C.ENCODING_PCM_FLOAT), encodings)
        assertEquals(speed, sink.playbackParameters)

        every { delegate.handleBuffer(any(), any(), any()) } answers {
            firstArg<ByteBuffer>().let { it.position(it.limit()) }
            true
        }
        sink.handleBuffer(first, 0, 1)
        sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 1_000, 1)
        assertEquals(listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT), encodings)
        verify(exactly = 2) { delegate.setPlaybackParameters(speed) }

        sink.setPlaybackParameters(PlaybackParameters.DEFAULT)
        sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 2_000, 1)
        assertEquals(C.ENCODING_PCM_FLOAT, encodings.last())
    }

    /** Efeito ligado e desligado no meio de uma faixa que começou sem ele: o decoder segue em float. */
    @Test
    fun precisionSink_effectTurnedOffMidTrack_returnsTo24BitOnTheNextBuffer() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val encodings = mutableListOf<Int>()
        every { delegate.configure(any(), any(), any()) } answers { encodings += firstArg<Format>().pcmEncoding }
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            firstArg<ByteBuffer>().let { it.position(it.limit()) }
            true
        }
        val outputs = mockk<AudioOutputs>(relaxed = true)
        var allowed = true
        every { outputs.floatAllowed } answers { allowed }
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null
        val sink = PrecisionSink(delegate, outputs)
        fun play() = sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 0, 1)

        sink.configure(pcmFormat(C.ENCODING_PCM_FLOAT, sampleRate = 96_000, channels = 2), 0, null)
        play()
        allowed = false
        play()
        allowed = true
        play()

        assertEquals(listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT), encodings)
    }

    @Test
    fun precisionSink_24BitHiRes_convertsCleanlyTo16BitWithoutClippingSpeedupOrDcOffset() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val configuredFormat = slot<Format>()
        val capturedBytes = mutableListOf<Byte>()

        every { delegate.configure(capture(configuredFormat), any(), any()) } returns Unit
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            val buf = firstArg<ByteBuffer>()
            while (buf.hasRemaining()) capturedBytes += buf.get()
            true
        }

        val outputs = mockk<AudioOutputs>(relaxed = true)
        // Hi-Res bloqueado (toggle off ou DSP 16-bit ativo): 24-bit precisa virar 16-bit limpo.
        every { outputs.floatAllowed } returns false
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        val sink = PrecisionSink(delegate, outputs)
        val sampleRate = 96_000
        val channels = 2
        val inputFmt = pcmFormat(C.ENCODING_PCM_24BIT, sampleRate = sampleRate, channels = channels)
        sink.configure(inputFmt, 0, null)

        assertEquals(C.ENCODING_PCM_16BIT, configuredFormat.captured.pcmEncoding)
        assertEquals(sampleRate, configuredFormat.captured.sampleRate)
        verify(exactly = 1) { delegate.configure(any(), any(), any()) }

        val frames = 4_800 // 50ms at 96kHz
        val amplitude = 0.5
        val input = ByteBuffer.allocateDirect(frames * channels * 3).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = (sin(2.0 * PI * 1000.0 * i / sampleRate) * amplitude * 8_388_607.0).toInt()
            repeat(channels) {
                input.put((sample and 0xFF).toByte())
                input.put(((sample shr 8) and 0xFF).toByte())
                input.put(((sample shr 16) and 0xFF).toByte())
            }
        }
        input.flip()

        assertTrue(sink.handleBuffer(input, 0L, 1))

        // Exact frame count preserved (no 2x speedup!)
        assertEquals(frames * channels * 2, capturedBytes.size)

        val outBuf = ByteBuffer.wrap(capturedBytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0.0
        var sumSq = 0.0
        var peak = 0.0
        var clipped = 0
        val totalSamples = frames * channels
        repeat(totalSamples) {
            val s = outBuf.short / 32768.0
            sum += s
            sumSq += s * s
            peak = maxOf(peak, abs(s))
            if (abs(s) >= 0.99) clipped++
        }
        val dc = sum / totalSamples
        val rms = sqrt(sumSq / totalSamples)
        val expectedRms = amplitude / sqrt(2.0)

        assertEquals("Peak amplitude must match unity gain", amplitude, peak, 0.005)
        assertEquals("RMS must match clean sine wave", expectedRms, rms, 0.005)
        assertTrue("DC offset must be ~0 (was $dc)", abs(dc) < 0.002)
        assertEquals("Zero clipped samples expected", 0, clipped)
    }

    @Test
    fun djFilter_bypassed_isBitExactZeroTruncationOn16BitPcm() {
        val processor = DjFilterAudioProcessor()
        val configured = processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        assertEquals(C.ENCODING_PCM_16BIT, configured.encoding)
        assertTrue(processor.isBypassed)
        processor.flush()

        val frames = 2_048
        val expected = ShortArray(frames * 2)
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            // Include full-scale extremes (-32768, 32767) and sine wave samples
            val l = when (i) {
                0 -> Short.MIN_VALUE
                1 -> Short.MAX_VALUE
                else -> (sin(2.0 * PI * 440.0 * i / 48_000.0) * 30_000.0).toInt().toShort()
            }
            val r = (-l.toInt()).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            expected[i * 2] = l
            expected[i * 2 + 1] = r
            input.putShort(l)
            input.putShort(r)
        }
        input.flip()

        processor.queueInput(input)
        val output = processor.output
        assertEquals(frames * 4, output.remaining())
        output.order(ByteOrder.nativeOrder())
        for (idx in expected.indices) {
            assertEquals("Bypassed DjFilter must not attenuate or alter sample $idx", expected[idx], output.short)
        }
    }

    @Test
    fun audioPass_blocksSamsungVendorFloatQuirk() {
        assertTrue(AudioPass.isSamsungVendorFloatQuirk("samsung"))
        assertTrue(AudioPass.isSamsungVendorFloatQuirk("Samsung"))
        assertTrue(AudioPass.isSamsungVendorFloatQuirk("SAMSUNG"))
        assertFalse(AudioPass.isSamsungVendorFloatQuirk("Google"))
        assertFalse(AudioPass.isSamsungVendorFloatQuirk("Sony"))
        assertFalse(AudioPass.isSamsungVendorFloatQuirk(null))
    }

    @Test
    fun normalizationDisabledByDefault_alwaysReturnsUnityGain() {
        val loudTrack = FormatEntity(
            id = "test_loud",
            itag = 251,
            mimeType = "audio/flac",
            codecs = "flac",
            bitrate = 900_000,
            sampleRate = 44_100,
            contentLength = 25_000_000L,
            loudnessDb = -14.0,
            perceptualLoudnessDb = -8.5,
            playbackUrl = null,
        )
        assertEquals(1.0f, calculateAudioNormalizationFactor(loudTrack, normalizeAudio = false), 1e-6f)
    }
}
