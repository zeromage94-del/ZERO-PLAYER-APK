package re.muwmix.yuma.playback.audio

import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.playback.audio.pass.AudioPass
import re.muwmix.yuma.playback.resolvePlaybackSourceLabel

/** What the player tells about the output must be what really leaves the app. */
class OutputSignalTruthTest {
    private val normal = mockk<AudioPass.Status>()

    private fun bitPerfect(
        status: AudioPass.Status = normal,
        mixer: Boolean = true,
        processors: Boolean = false,
        reworked: Boolean = false,
        volume: Float = 1f,
    ) = isOutputBitPerfect(status, mixer, processors, reworked, volume)

    @Test
    fun `a bit-perfect mixer does not make altered audio bit-perfect`() {
        assertTrue(bitPerfect())
        assertFalse(bitPerfect(processors = true))
        assertFalse(bitPerfect(reworked = true))
        assertFalse(bitPerfect(volume = 0.8f))
        assertFalse(bitPerfect(mixer = false))
    }

    @Test
    fun `the exclusive output answers for itself`() {
        val untouched = mockk<AudioPass.Status.Playing> { every { this@mockk.exact } returns true }
        val converted = mockk<AudioPass.Status.Playing> { every { this@mockk.exact } returns false }
        assertTrue(bitPerfect(status = untouched, mixer = false))
        assertFalse(bitPerfect(status = converted, mixer = true))
    }

    @Test
    fun `the output rate is only stated where it is known`() {
        assertTrue(isOutputSignalKnown(normal, hasDacMixer = false, activeKind = AudioOutputs.Kind.PHONE))
        assertTrue(isOutputSignalKnown(normal, hasDacMixer = true, activeKind = AudioOutputs.Kind.USB))
        assertFalse(isOutputSignalKnown(normal, hasDacMixer = false, activeKind = AudioOutputs.Kind.BLUETOOTH))
        assertFalse(isOutputSignalKnown(normal, hasDacMixer = false, activeKind = AudioOutputs.Kind.USB))
    }

    @Test
    fun `an offline MP3 shows the rate the player measured`() {
        fun label(live: String?) =
            resolvePlaybackSourceLabel(
                mediaId = "content://media/external/audio/media/7",
                isLocalSong = true,
                selectedSource = PlaybackSource.YT_MUSIC,
                actualSource = null,
                format = null,
                liveAudioFormat = live,
            )
        assertEquals("MP3 320 Offline", label("MP3 · 320 kbps"))
        assertEquals("MP3 192 Offline", label("MP3 · 192 kbps"))
        assertEquals("MP3 Offline", label("MP3"))
    }
}
