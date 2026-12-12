package moe.rukamori.archivetune.unison

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnisonIdTest {
    @Test
    fun spotifyIdsSkipTheVideoLookup() {
        assertFalse(Unison.isYouTubeId("spotify:track:4uLU6hMCjMI75M1A2tKUQC"))
        assertFalse(Unison.isYouTubeId("spotify:4uLU6hMCjMI75M1A2tKUQC"))
        assertFalse(Unison.isYouTubeId(" "))
        assertTrue(Unison.isYouTubeId("dQw4w9WgXcQ"))
    }
}
