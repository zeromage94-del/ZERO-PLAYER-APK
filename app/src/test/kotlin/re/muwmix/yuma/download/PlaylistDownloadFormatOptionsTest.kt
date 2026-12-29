package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDownloadFormatOptionsTest {
    private val allThree =
        listOf(PlaylistDownloadFormat.FLAC, PlaylistDownloadFormat.MP3_320, PlaylistDownloadFormat.YOUTUBE)

    @Test
    fun `three options are always listed with Qobuz or Monochrome configured`() {
        val options = PlaylistDownloadFormatOptions.options(canDownloadQobuz = true)
        assertEquals(allThree, options.map { it.format })
        assertTrue(options.all { it.enabled })
        assertEquals(5, PlaylistDownloadFormat.MP3_320.qobuzFormatId)
    }

    @Test
    fun `three options are always listed without Qobuz and YouTube stays enabled`() {
        val options = PlaylistDownloadFormatOptions.options(canDownloadQobuz = false)
        assertEquals(allThree, options.map { it.format })
        assertFalse(options.first { it.format == PlaylistDownloadFormat.FLAC }.enabled)
        assertFalse(options.first { it.format == PlaylistDownloadFormat.MP3_320 }.enabled)
        assertTrue(options.first { it.format == PlaylistDownloadFormat.YOUTUBE }.enabled)
    }

    @Test
    fun `YouTube Opus AAC is enabled with or without Qobuz`() {
        assertTrue(PlaylistDownloadFormatOptions.isEnabled(PlaylistDownloadFormat.YOUTUBE, canDownloadQobuz = true))
        assertTrue(PlaylistDownloadFormatOptions.isEnabled(PlaylistDownloadFormat.YOUTUBE, canDownloadQobuz = false))
    }

    @Test
    fun `initial selection keeps YouTube and MP3_320 when lossless source is available`() {
        assertEquals(
            PlaylistDownloadFormat.YOUTUBE,
            PlaylistDownloadFormatOptions.initialSelection(PlaylistDownloadFormat.YOUTUBE, canDownloadQobuz = true),
        )
        assertEquals(
            PlaylistDownloadFormat.MP3_320,
            PlaylistDownloadFormatOptions.initialSelection(PlaylistDownloadFormat.MP3_320, canDownloadQobuz = true),
        )
    }

    @Test
    fun `initial selection falls back to YouTube only when Qobuz is unavailable`() {
        assertEquals(
            PlaylistDownloadFormat.YOUTUBE,
            PlaylistDownloadFormatOptions.initialSelection(PlaylistDownloadFormat.FLAC, canDownloadQobuz = false),
        )
        assertEquals(
            PlaylistDownloadFormat.YOUTUBE,
            PlaylistDownloadFormatOptions.initialSelection(PlaylistDownloadFormat.MP3_320, canDownloadQobuz = false),
        )
        assertEquals(
            PlaylistDownloadFormat.FLAC,
            PlaylistDownloadFormatOptions.initialSelection(PlaylistDownloadFormat.FLAC, canDownloadQobuz = true),
        )
    }

    @Test
    fun `saved format name is restored and invalid names use the default`() {
        assertEquals(PlaylistDownloadFormat.YOUTUBE, PlaylistDownloadFormatOptions.fromSavedName("YOUTUBE", true))
        assertEquals(PlaylistDownloadFormat.MP3_320, PlaylistDownloadFormatOptions.fromSavedName("MP3_320", true))
        assertEquals(PlaylistDownloadFormat.YOUTUBE, PlaylistDownloadFormatOptions.fromSavedName("MP3_320", false))
        assertEquals(PlaylistDownloadFormat.FLAC, PlaylistDownloadFormatOptions.fromSavedName("lixo", true))
        assertEquals(PlaylistDownloadFormat.YOUTUBE, PlaylistDownloadFormatOptions.fromSavedName(null, false))
    }
}
