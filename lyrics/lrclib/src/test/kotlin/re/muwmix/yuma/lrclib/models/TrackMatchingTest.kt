// YumaPlayer (2026) | Original work by MuwMix / GPL-3.0 License

package re.muwmix.yuma.lrclib.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackMatchingTest {
    @Test
    fun `bestMatchingFor returns null on empty list`() {
        assertNull(emptyList<Track>().bestMatchingFor(duration = 180))
    }

    @Test
    fun `bestMatchingFor selects closest duration within 2 seconds`() {
        val far = Track(1, "Song", "Artist", 190.0, "plain", null)
        val close = Track(2, "Song", "Artist", 181.0, "plain", "[00:01.00] synced")
        val tracks = listOf(far, close)

        assertEquals(close, tracks.bestMatchingFor(duration = 180))
    }

    @Test
    fun `bestMatchingFor returns null when all tracks exceed 2 second delta`() {
        val tracks = listOf(Track(1, "Song", "Artist", 185.0, "plain", null))
        assertNull(tracks.bestMatchingFor(duration = 180))
    }

    @Test
    fun `bestMatchingFor with unknown duration prefers matching title and artist`() {
        val wrong = Track(1, "Other", "Someone", 200.0, "plain", null)
        val exact = Track(2, "Nightcall", "Kavinsky", 258.0, "plain", "[00:05.00] synced")

        val matched = listOf(wrong, exact).bestMatchingFor(
            duration = -1,
            trackName = "nightcall",
            artistName = "kavinsky",
        )

        assertEquals(exact, matched)
    }

    @Test
    fun `synced lyrics win over plain ones of the same recording`() {
        val plainExact = Track(1, "Go", "Grimes", 240.0, "plain", null)
        val syncedClose = Track(2, "Go", "Grimes", 241.0, "plain", "[00:07.20] synced")
        val syncedOther = Track(3, "Go", "Grimes", 151.0, "plain", "[00:07.20] another version")

        assertEquals(syncedClose, listOf(plainExact, syncedClose, syncedOther).bestMatchingFor(duration = 240))
        assertEquals(plainExact, listOf(plainExact, syncedOther).bestMatchingFor(duration = 240))
    }

    @Test
    fun `featured artist is dropped from the searched title`() {
        assertEquals("Go", searchableTitle("Go (part. Blood Diamonds)"))
        assertEquals("Venus Fly", searchableTitle("Venus Fly (part. Janelle Monáe)"))
        assertEquals("Go", searchableTitle("Go (feat. Blood Diamonds)"))
        assertEquals("Go", searchableTitle("Go [ft. Blood Diamonds]"))
        assertEquals("Go", searchableTitle("Go feat. Blood Diamonds"))
        assertEquals("Go (Remix)", searchableTitle("Go (feat. Blood Diamonds) (Remix)"))
    }

    @Test
    fun `titles without a featured artist stay the same`() {
        listOf(
            "Another Brick in the Wall (Part 2)",
            "Another Brick in the Wall (Part. 2)",
            "Shine On (Part. IV)",
            "Go (Live)",
            "Defeat the Low",
            "6 Ft Under",
            "(feat. Someone)",
        ).forEach { assertEquals(it, searchableTitle(it)) }
    }

    @Test
    fun `primary artist is the first of the list`() {
        assertEquals("Grimes", primaryArtist("Grimes, Janelle Monáe"))
        assertEquals("Grimes", primaryArtist("Grimes"))
    }
}
