package re.muwmix.yuma.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreViewModelTest {
    @Test
    fun `parses M3U playlist with UTF-8 BOM prefix on EXTM3U header`() {
        val lines = listOf(
            "\uFEFF#EXTM3U",
            "#EXTINF:215,Radiohead - Creep",
            "https://example.com/creep.flac",
            "#EXTINF:180,Daft Punk;Pharrell Williams - Get Lucky",
            "https://example.com/get_lucky.flac",
        )

        val songs = parseM3uLines(lines)

        assertEquals(2, songs.size)
        assertEquals("Creep", songs[0].song.title)
        assertEquals(listOf("Radiohead"), songs[0].artists.map { it.name })
        assertEquals("Get Lucky", songs[1].song.title)
        assertEquals(listOf("Daft Punk", "Pharrell Williams"), songs[1].artists.map { it.name })
    }

    @Test
    fun `parses standard M3U playlist without BOM`() {
        val lines = listOf(
            "#EXTM3U",
            "#EXTINF:200,Pink Floyd - Time",
            "/music/time.flac",
        )

        val songs = parseM3uLines(lines)

        assertEquals(1, songs.size)
        assertEquals("Time", songs[0].song.title)
        assertEquals(listOf("Pink Floyd"), songs[0].artists.map { it.name })
    }

    @Test
    fun `returns empty list for non-EXTM3U content`() {
        val lines = listOf(
            "<html>Not a playlist</html>",
            "#EXTINF:200,Artist - Title",
        )

        val songs = parseM3uLines(lines)

        assertTrue(songs.isEmpty())
    }
}
