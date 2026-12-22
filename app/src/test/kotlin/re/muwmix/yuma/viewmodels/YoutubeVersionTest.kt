package re.muwmix.yuma.viewmodels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.innertube.models.Album
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.ui.menu.versionSummary
import re.muwmix.yuma.utils.looksLikeLink
import re.muwmix.yuma.utils.youtubeVideoId

class YoutubeVersionTest {
    private fun song(id: String) = SongItem(id = id, title = id, artists = listOf(Artist("Phoenix", null)), duration = 245, thumbnail = "")

    @Test
    fun `every usual form of link gives the video`() {
        listOf(
            "https://www.youtube.com/watch?v=4LV7d92oPmY",
            "https://music.youtube.com/watch?v=4LV7d92oPmY&si=abc",
            "https://m.youtube.com/watch?list=PL1&v=4LV7d92oPmY",
            "https://youtu.be/4LV7d92oPmY?si=x",
            " youtu.be/4LV7d92oPmY ",
            "https://youtube.com/shorts/4LV7d92oPmY",
        ).forEach { assertEquals(it, "4LV7d92oPmY", youtubeVideoId(it)) }
    }

    @Test
    fun `other sites and plain words are not videos`() {
        assertNull(youtubeVideoId("https://notyoutube.com/watch?v=4LV7d92oPmY"))
        assertNull(youtubeVideoId("https://youtube.com.evil.net/watch?v=4LV7d92oPmY"))
        assertNull(youtubeVideoId("https://www.youtube.com/playlist?list=PL1"))
        // Onze letras também podem ser o nome de uma música.
        assertNull(youtubeVideoId("Lisztomania"))
        assertFalse(looksLikeLink("Phoenix Lisztomania"))
        assertTrue(looksLikeLink("https://open.spotify.com/track/1"))
    }

    @Test
    fun `the current version leads and nothing repeats`() {
        val shown = versionsToShow(song("now"), listOf(song("a"), song("now")), listOf(song("a"), song("clip")))
        assertEquals(listOf("now", "a", "clip"), shown.map { it.id })
        assertTrue(versionsToShow(null, null, null).isEmpty())
    }

    @Test
    fun `a clip is told from the album recording`() {
        assertEquals("Phoenix · Vídeo · 4:05", song("a").versionSummary("Vídeo"))
        assertEquals("Phoenix · Bankrupt! · 4:05", song("a").copy(album = Album("Bankrupt!", "MPREb")).versionSummary("Vídeo"))
    }
}
