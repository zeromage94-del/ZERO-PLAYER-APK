/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackShareTextTest {
    private fun share(id: String, title: String = "Song", artist: String = "Artist") = trackShareText(id, title, artist)

    @Test
    fun `a YouTube track is shared by its link`() {
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", share("dQw4w9WgXcQ"))
    }

    @Test
    fun `a Spotify track is shared by its Spotify link`() {
        val id = "4uLU6hMCjMI75M1A2tKUQC"
        assertEquals("https://open.spotify.com/track/$id", share("spotify:$id"))
        assertEquals("https://open.spotify.com/track/$id", share("spotify:track:$id"))
    }

    @Test
    fun `a file on the device is shared by name and never as a link`() {
        assertEquals("Song - Artist", share("local:12"))
        assertEquals("Song", share("local:12", artist = ""))
        assertNull(share("local:12", title = "", artist = " "))
    }

    @Test
    fun `without a track there is nothing to share`() {
        assertNull(share(""))
    }

    @Test
    fun `only a track with an address has a link`() {
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", trackLink("dQw4w9WgXcQ"))
        assertEquals("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", trackLink("4uLU6hMCjMI75M1A2tKUQC"))
        assertNull(trackLink("local:12"))
        assertNull(trackLink(""))
    }
}
