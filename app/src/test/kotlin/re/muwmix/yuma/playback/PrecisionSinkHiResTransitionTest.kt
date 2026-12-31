package re.muwmix.yuma.playback

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import io.mockk.every
import io.mockk.mockk
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.HiResOutputKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey
import re.muwmix.yuma.playback.audio.AudioOutputs
import re.muwmix.yuma.playback.audio.PrecisionSink
import re.muwmix.yuma.playback.audio.PureSound
import re.muwmix.yuma.playback.audio.StreamInspector
import re.muwmix.yuma.playback.audio.pass.LabSound
import re.muwmix.yuma.playback.audio.pass.PassBlocker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PrecisionSinkHiResTransitionTest {
    private fun pcmFormat(encoding: Int, sampleRate: Int = 96_000, channels: Int = 2): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelCount(channels)
            .build()

    @Test
    fun `hiResAllowed false to true on 16-bit decoded stream requests clean reconfigure`() {
        val delegate = mockk<AudioSink>(relaxed = true)
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            firstArg<ByteBuffer>().let { it.position(it.limit()) }
            true
        }
        val outputs = mockk<AudioOutputs>(relaxed = true)
        var allowed = false
        every { outputs.floatAllowed } answers { allowed }
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        var reconfigureCount = 0
        val inspector = object : StreamInspector {
            override fun onHiResReconfigureNeeded() {
                reconfigureCount++
            }
        }

        val sink = PrecisionSink(delegate, outputs, inspector)
        sink.configure(pcmFormat(C.ENCODING_PCM_16BIT, sampleRate = 96_000), 0, null)
        sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 0L, 1)
        assertEquals(0, reconfigureCount)

        // Effect disabled mid-track -> hiResAllowed transitions false -> true while decoder is in 16-bit
        allowed = true
        sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 1_000L, 1)
        assertEquals(1, reconfigureCount)

        // Subsequent buffers with hiResAllowed staying true must NOT re-trigger reconfigure
        sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 2_000L, 1)
        assertEquals(1, reconfigureCount)
    }

    @Test
    fun `hiResAllowed false to true on float 24-bit stream switches sink directly without renderer restart`() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val configuredEncodings = mutableListOf<Int>()
        every { delegate.configure(any(), any(), any()) } answers {
            configuredEncodings += firstArg<Format>().pcmEncoding
        }
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            firstArg<ByteBuffer>().let { it.position(it.limit()) }
            true
        }
        val outputs = mockk<AudioOutputs>(relaxed = true)
        var allowed = false
        every { outputs.floatAllowed } answers { allowed }
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        var reconfigureCount = 0
        val inspector = object : StreamInspector {
            override fun onHiResReconfigureNeeded() {
                reconfigureCount++
            }
        }

        val sink = PrecisionSink(delegate, outputs, inspector)
        sink.configure(pcmFormat(C.ENCODING_PCM_24BIT, sampleRate = 96_000), 0, null)
        sink.handleBuffer(ByteBuffer.allocateDirect(96).order(ByteOrder.LITTLE_ENDIAN), 0L, 1)
        assertEquals(C.ENCODING_PCM_16BIT, configuredEncodings.last())

        allowed = true
        sink.handleBuffer(ByteBuffer.allocateDirect(96).order(ByteOrder.LITTLE_ENDIAN), 1_000L, 1)
        assertEquals(C.ENCODING_PCM_24BIT, configuredEncodings.last())
        assertEquals(0, reconfigureCount)
    }

    @Test
    fun `pure audio already active never triggers unnecessary hi-res reconfigure`() {
        val delegate = mockk<AudioSink>(relaxed = true)
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            firstArg<ByteBuffer>().let { it.position(it.limit()) }
            true
        }
        val outputs = mockk<AudioOutputs>(relaxed = true)
        every { outputs.floatAllowed } returns true
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        var reconfigureCount = 0
        val inspector = object : StreamInspector {
            override fun onHiResReconfigureNeeded() {
                reconfigureCount++
            }
        }

        val sink = PrecisionSink(delegate, outputs, inspector)
        sink.configure(pcmFormat(C.ENCODING_PCM_16BIT, sampleRate = 44_100), 0, null)
        sink.handleBuffer(ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN), 0L, 1)
        assertEquals(0, reconfigureCount)
    }

    @Test
    fun `PureSound hiResAllowed respects all HiResIncompatibleBlockers and allows pure audio`() {
        assertEquals(
            setOf(
                PassBlocker.EQUALIZER,
                PassBlocker.AUDIO_FX,
                PassBlocker.TRANSITIONS,
                PassBlocker.SILENCE_OR_HAPTICS,
            ),
            PureSound.HiResIncompatibleBlockers,
        )

        val basePrefs = mutablePreferencesOf(HiResOutputKey to true)
        assertTrue(PureSound.hiResAllowed(basePrefs, LabSound(), labBypassed = false))
        assertFalse(PureSound.hiResAllowed(basePrefs, LabSound(eq = true), labBypassed = false))
        assertFalse(PureSound.hiResAllowed(basePrefs, LabSound(reverb = true), labBypassed = false))
        assertTrue(PureSound.hiResAllowed(basePrefs, LabSound(eq = true, reverb = true), labBypassed = true))

        val withTransitions = mutablePreferencesOf(HiResOutputKey to true, TransitionModeKey to TransitionMode.CROSSFADE.name)
        assertFalse(PureSound.hiResAllowed(withTransitions, LabSound(), labBypassed = false))

        val withSkipSilence = mutablePreferencesOf(HiResOutputKey to true, SkipSilenceKey to true)
        assertFalse(PureSound.hiResAllowed(withSkipSilence, LabSound(), labBypassed = false))

        val withNormOnly = mutablePreferencesOf(HiResOutputKey to true, AudioNormalizationKey to true)
        assertTrue(PureSound.hiResAllowed(withNormOnly, LabSound(), labBypassed = false))
    }

    @Test
    fun `16-bit Bluetooth A2DP receives TPDF-dithered 16-bit PCM instead of raw float and restores hi-res on disconnect`() {
        val delegate = mockk<AudioSink>(relaxed = true)
        val configuredEncodings = mutableListOf<Int>()
        every { delegate.configure(any(), any(), any()) } answers {
            configuredEncodings += firstArg<Format>().pcmEncoding
        }
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            firstArg<ByteBuffer>().let { it.position(it.limit()) }
            true
        }
        val outputs = mockk<AudioOutputs>(relaxed = true)
        var bt16Bit = true
        every { outputs.floatAllowed } returns true
        every { outputs.activeOutputIs16BitBluetooth } answers { bt16Bit }
        every { outputs.fixedOutputRate } returns null
        every { outputs.effectRateCap } returns null

        var lastDithered = false
        val inspector = object : StreamInspector {
            override fun onProcessing(resampler: re.muwmix.yuma.playback.audio.SincResampler?, dithered: Boolean) {
                lastDithered = dithered
            }
        }

        val sink = PrecisionSink(delegate, outputs, inspector)
        sink.configure(pcmFormat(C.ENCODING_PCM_FLOAT, sampleRate = 96_000), 0, null)
        sink.handleBuffer(ByteBuffer.allocateDirect(128).order(ByteOrder.LITTLE_ENDIAN), 0L, 1)
        assertEquals(C.ENCODING_PCM_16BIT, configuredEncodings.last())
        assertTrue(lastDithered)

        // Switching to a 24-bit LDAC headset or USB DAC restores float/24-bit seamlessly
        bt16Bit = false
        sink.handleBuffer(ByteBuffer.allocateDirect(128).order(ByteOrder.LITTLE_ENDIAN), 1_000L, 1)
        assertEquals(C.ENCODING_PCM_FLOAT, configuredEncodings.last())
        assertFalse(lastDithered)
    }
}
