package re.muwmix.yuma.playback.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata

class SongCounterpartMatcherTest {
    private fun video(title: String, artist: String, seconds: Int, thumbnail: String? = null) =
        MediaMetadata(
            id = "video",
            title = title,
            artists = listOf(MediaMetadata.Artist(null, artist)),
            duration = seconds,
            thumbnailUrl = thumbnail,
            isMusicVideo = thumbnail == null,
        )

    private fun song(title: String, artist: String, seconds: Int?, id: String = "song") =
        SongItem(id = id, title = title, artists = listOf(Artist(artist, null)), duration = seconds, thumbnail = "")

    private fun picked(video: MediaMetadata, vararg songs: SongItem) = SongCounterpartMatcher.pick(video, songs.toList())?.id

    @Test
    fun `an official video finds the studio recording`() {
        assertEquals("song", picked(video("Grimes - Genesis (Official Video)", "GrimesVEVO", 380), song("Genesis", "Grimes", 255)))
        assertEquals("song", picked(video("Bohemian Rhapsody", "Queen", 367), song("Bohemian Rhapsody", "Queen", 354)))
    }

    @Test
    fun `a long video with scenes still finds its song by the exact title`() {
        assertEquals("song", picked(video("Venus Fly (part. Janelle Monáe)", "Grimes", 444), song("Venus Fly (feat. Janelle Monáe)", "Grimes", 225)))
        assertNull(picked(video("Venus", "Grimes", 444), song("Venus Fly", "Grimes", 225)))
    }

    @Test
    fun `the official video tag also goes away without parentheses`() {
        val clip = video("I Won't Let You Down - Official Video", "OK Go", 320)
        assertEquals("song", picked(clip, song("I Won't Let You Down", "OK Go", 222)))
        assertEquals("song", picked(video("India.Arie - Video", "India.Arie", 250), song("Video", "India.Arie", 245)))
    }

    @Test
    fun `another version of the song is not the song`() {
        val video = video("No Idea", "Don Toliver", 160)
        assertNull(picked(video, song("No Idea (Slowed + Reverb)", "Don Toliver", 180)))
        assertNull(picked(video, song("No Idea (Live)", "Don Toliver", 165)))
        assertNull(picked(video("Evidências (Ao Vivo)", "Chitãozinho & Xororó", 280), song("Evidências", "Chitãozinho & Xororó", 279)))
    }

    @Test
    fun `another artist or the same id is refused`() {
        assertNull(picked(video("Hello", "Adele", 367), song("Hello", "Lionel Richie", 250)))
        assertNull(picked(video("Hello", "Adele", 295), song("Hello", "Adele", 295, id = "video")))
    }

    @Test
    fun `library tracks are recognised as videos by the thumbnail`() {
        assertTrue(SongCounterpartMatcher.isMusicVideo(video("a", "b", 1, "https://i.ytimg.com/vi/abc/hqdefault.jpg")))
        assertFalse(SongCounterpartMatcher.isMusicVideo(video("a", "b", 1, "https://lh3.googleusercontent.com/abc=w60")))
    }
}
