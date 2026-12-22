package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.spotify.models.SpotifyTrack

class KeptPlaylistsTest {
    private fun tracks(vararg ids: String) = ids.map { SpotifyTrack(id = it, name = "song $it") }

    @Test
    fun `only what came after is new`() {
        assertEquals(listOf("c", "d"), KeptPlaylists.newTracks(tracks("a", "b", "c", "d", "c", ""), setOf("a", "b", "gone")).map { it.id })
        assertTrue(KeptPlaylists.newTracks(tracks("a"), setOf("a")).isEmpty())
    }

    @Test
    fun `a round has a limit and takes the latest additions first`() {
        assertEquals(listOf("c", "d"), KeptPlaylists.newTracks(tracks("a", "b", "c", "d"), emptySet(), limit = 2).map { it.id })
    }

    @Test
    fun `what is kept survives being written and read`() {
        val kept = mapOf("p" to KeptPlaylist("p", "Estrada \"2\"", PlaylistDownloadFormat.MP3_320, setOf("a", "b")))
        assertEquals(kept, KeptPlaylists.decode(KeptPlaylists.encode(kept)))
    }

    @Test
    fun `a damaged file is an empty list, not a crash`() {
        assertTrue(KeptPlaylists.decode("{oops").isEmpty())
        assertTrue(KeptPlaylists.decode("""[{"id":"p","name":"n","format":"OGG","known":[]}]""").isEmpty())
    }
}
