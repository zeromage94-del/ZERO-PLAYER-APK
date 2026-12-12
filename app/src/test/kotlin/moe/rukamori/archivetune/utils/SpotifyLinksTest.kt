package moe.rukamori.archivetune.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyLinksTest {
    @Test
    fun playlistLinkWithShareParams() {
        val f = SpotifyLinks.find("Ouve essa: https://open.spotify.com/playlist/37i9dQZF1DX0XUsuxWHRQd?si=abc123&pi=x")
        assertEquals(SpotifyLinks.Found(SpotifyLinks.Kind.PLAYLIST, "37i9dQZF1DX0XUsuxWHRQd"), f)
        assertEquals("spotify_playlist/37i9dQZF1DX0XUsuxWHRQd", f?.route)
    }

    @Test
    fun intlPrefixAndAlbum() {
        val f = SpotifyLinks.find("https://open.spotify.com/intl-pt/album/4m2880jivSbbyEGAKfITCa")
        assertEquals("spotify_album/4m2880jivSbbyEGAKfITCa", f?.route)
    }

    @Test
    fun spotifyUri() {
        assertEquals("spotify_playlist/37i9dQZF1EIX7qYlI4kyij", SpotifyLinks.find("spotify:playlist:37i9dQZF1EIX7qYlI4kyij")?.route)
    }

    @Test
    fun ignoresTracksArtistsAndOtherHosts() {
        assertNull(SpotifyLinks.find("https://open.spotify.com/track/4iV5W9uYEdYUVa79Axb7Rh"))
        assertNull(SpotifyLinks.find("https://open.spotify.com/artist/0oSGxfWSnnOXhD2fKuz2Gy"))
        assertNull(SpotifyLinks.find("https://evil.example.com/playlist/37i9dQZF1DX0XUsuxWHRQd"))
        assertNull(SpotifyLinks.find("Pumped Up Kicks Foster The People"))
    }

    @Test
    fun trackLinksAreFoundOnlyByFindTrackId() {
        assertEquals("4iV5W9uYEdYUVa79Axb7Rh", SpotifyLinks.findTrackId("https://open.spotify.com/track/4iV5W9uYEdYUVa79Axb7Rh?si=xyz"))
        assertEquals("4iV5W9uYEdYUVa79Axb7Rh", SpotifyLinks.findTrackId("Escuta: https://open.spotify.com/intl-pt/track/4iV5W9uYEdYUVa79Axb7Rh."))
        assertEquals("4iV5W9uYEdYUVa79Axb7Rh", SpotifyLinks.findTrackId("spotify:track:4iV5W9uYEdYUVa79Axb7Rh"))
        assertNull(SpotifyLinks.findTrackId("https://open.spotify.com/playlist/37i9dQZF1DX0XUsuxWHRQd"))
        assertNull(SpotifyLinks.findTrackId("https://evil.example.com/track/4iV5W9uYEdYUVa79Axb7Rh"))
        assertNull(SpotifyLinks.findTrackId(null))
    }
}
