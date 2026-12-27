package re.muwmix.yuma.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.playback.audio.AudioSignalPathState
import re.muwmix.yuma.playback.resolvePlaybackSourceLabel

class SignalSummaryTest {
    private fun label(
        selected: PlaybackSource,
        actual: PlaybackSource?,
        isLocal: Boolean = false,
    ) = resolvePlaybackSourceLabel(
        mediaId = "abc",
        isLocalSong = isLocal,
        selectedSource = selected,
        actualSource = actual,
        format = null,
        liveAudioFormat = null,
    )

    @Test
    fun `the origin follows the labels the player connection really produces`() {
        assertEquals(SignalOrigin.OFFLINE, signalOriginOf(label(PlaybackSource.FLAC, null, isLocal = true)))
        assertEquals(SignalOrigin.STREAM, signalOriginOf(label(PlaybackSource.FLAC, PlaybackSource.FLAC)))
        assertEquals(SignalOrigin.YOUTUBE, signalOriginOf(label(PlaybackSource.YT_MUSIC, PlaybackSource.YT_MUSIC)))
        assertEquals(SignalOrigin.FLAC_UNAVAILABLE, signalOriginOf(label(PlaybackSource.FLAC, PlaybackSource.YT_MUSIC)))
        assertEquals(SignalOrigin.UNKNOWN, signalOriginOf(label(PlaybackSource.FLAC, null)))
    }

    @Test
    fun `an active effect is never reported as untouched sound`() {
        val clean = AudioSignalPathState()
        assertFalse(signalSummaryOf(clean, "").isProcessed)
        val equalized = clean.copy(
            dsp = AudioSignalPathState.DspStage(activeProcessors = listOf(AudioSignalPathState.DspProcessor.CUSTOM_EQ)),
        )
        assertTrue(signalSummaryOf(equalized, "").isProcessed)
        assertNull(signalSummaryOf(clean, "").quality)
    }
}
