package moe.rukamori.archivetune.db.entities

import moe.rukamori.archivetune.constants.LikeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongEntityLikeTest {
    private val song = SongEntity(id = "id", title = "Song")

    @Test
    fun unlikingASongLikedOnBothSourcesClearsEveryFlag() {
        val likedBoth = song.copy(liked = true, likedYtm = true, likedSpotify = true)

        for (source in LikeSource.entries) {
            val unliked = likedBoth.localToggleLike(source)
            assertFalse(unliked.liked)
            assertFalse(unliked.likedYtm)
            assertFalse(unliked.likedSpotify)
            assertNull(unliked.likedDate)
        }
    }

    @Test
    fun likingSetsOnlyTheChosenSourceAndKeepsTheOther() {
        val ytm = song.localToggleLike(LikeSource.YTM)
        assertTrue(ytm.liked)
        assertTrue(ytm.likedYtm)
        assertFalse(ytm.likedSpotify)
        assertNotNull(ytm.likedDate)
        assertNotNull(ytm.inLibrary)

        val spotify = song.copy(likedYtm = false, likedSpotify = false).localToggleLike(LikeSource.SPOTIFY)
        assertTrue(spotify.likedSpotify)
        assertFalse(spotify.likedYtm)
    }

    @Test
    fun likingThenUnlikingReturnsToNotLiked() {
        val roundTrip = song.localToggleLike(LikeSource.SPOTIFY).localToggleLike(LikeSource.SPOTIFY)
        assertEquals(false, roundTrip.liked)
        assertEquals(false, roundTrip.likedSpotify)
    }
}
