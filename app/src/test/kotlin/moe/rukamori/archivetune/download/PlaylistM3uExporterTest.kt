package moe.rukamori.archivetune.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistM3uExporterTest {

    @Test
    fun `builds valid M3U8 with relative forward-slash paths and playlist header`() {
        val m3u = PlaylistM3uExporter.buildM3u8(
            playlistName = "Tudao",
            entries = listOf(
                M3uEntry("Lisztomania", "Phoenix", 241, "..\\Phoenix\\Wolfgang Amadeus Phoenix\\Lisztomania.flac"),
                M3uEntry("Last Nite", "The Strokes", 193, "../The Strokes/Is This It/Last Nite.mp3"),
            ),
        )
        val lines = m3u.trim().lines()
        assertEquals("#EXTM3U", lines[0])
        assertEquals("#PLAYLIST:Tudao", lines[1])
        assertEquals("#EXTINF:241,Phoenix - Lisztomania", lines[2])
        assertEquals("../Phoenix/Wolfgang Amadeus Phoenix/Lisztomania.flac", lines[3])
        assertEquals("#EXTINF:193,The Strokes - Last Nite", lines[4])
        assertEquals("../The Strokes/Is This It/Last Nite.mp3", lines[5])
        assertTrue(!m3u.contains("\\"))
    }
}
