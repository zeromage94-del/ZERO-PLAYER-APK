package re.muwmix.yuma.ui.component.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.muwmix.yuma.playback.audio.AudioSignalPathState.SourceStage
import java.util.Locale

class AudioQualityTest {
    private val pt = Locale.forLanguageTag("pt-BR")

    private fun labels(quality: AudioQuality?) = quality?.shortLabel to quality?.fullLabel(pt)

    @Test
    fun `without a confirmed format there is no badge`() {
        assertNull(audioQualityOf(SourceStage()))
        assertNull(audioQualityOf(codec = "UNKNOWN"))
    }

    @Test
    fun `lossless shows bits and rate`() {
        val hiRes = audioQualityOf(SourceStage(codec = "FLAC", bitsPerSample = 24, sampleRateHz = 96_000))
        assertEquals("FLAC 24-bit" to "FLAC 24-bit · 96 kHz", labels(hiRes))
        assertEquals(QualityTier.HIGH_RES, hiRes?.tier)

        val cd = audioQualityOf(SourceStage(codec = "FLAC", bitsPerSample = 16, sampleRateHz = 44_100))
        assertEquals("FLAC 16-bit" to "FLAC 16-bit · 44,1 kHz", labels(cd))
        assertEquals(QualityTier.LOSSLESS, cd?.tier)
    }

    @Test
    fun `lossless without known bits does not invent them`() {
        assertEquals("FLAC" to "FLAC", labels(audioQualityOf(codec = "FLAC")))
        assertEquals("FLAC" to "FLAC · 48 kHz", labels(audioQualityOf(codec = "FLAC", sampleRateHz = 48_000)))
    }

    @Test
    fun `the name is the real codec`() {
        assertEquals("ALAC 24-bit", audioQualityOf(codec = "ALAC", bits = 24)?.shortLabel)
        assertEquals("WAV 16-bit", audioQualityOf(codec = "X-WAV", bits = 16)?.shortLabel)
        assertEquals("MP3", audioQualityOf(codec = "", mimeType = "audio/mpeg")?.shortLabel)
        assertEquals("AAC", audioQualityOf(codec = "mp4a.40.2")?.shortLabel)
    }

    @Test
    fun `lossy shows only a measured bitrate`() {
        assertEquals("MP3" to "MP3", labels(audioQualityOf(codec = "MP3")))
        assertEquals("MP3 320" to "MP3 · 320 kbps", labels(audioQualityOf(codec = "MP3", bitrateBps = 320_000)))
        assertEquals("OGG 320" to "OGG · 320 kbps", labels(audioQualityOf(codec = "VORBIS", bitrateBps = 319_000)))
    }

    @Test
    fun `lossy never claims bits`() {
        val opus = audioQualityOf(codec = "OPUS", bits = 16, sampleRateHz = 48_000, bitrateBps = 158_000)
        assertEquals("Opus 160" to "Opus · 160 kbps", labels(opus))
        assertEquals(QualityTier.LOSSY, opus?.tier)
    }

    @Test
    fun `a bitrate far from the standard ones stays as measured`() {
        assertEquals("Opus 141", audioQualityOf(codec = "OPUS", bitrateBps = 141_200)?.shortLabel)
    }
}
