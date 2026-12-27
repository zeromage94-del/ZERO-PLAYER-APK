package re.muwmix.yuma.download

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupersededCopyRulesTest {
    private fun same(
        title: String,
        vararg otherTitles: String,
        artist: String = "Artist",
        otherArtist: String = "Artist",
        durationSec: Int? = 200,
        otherDurationSec: Int? = 200,
    ) = SupersededCopyRules.isSameRecording(title, artist, durationSec, otherTitles.toList(), otherArtist, otherDurationSec)

    @Test
    fun `the same recording has the title, an artist and the duration in common`() {
        assertTrue(same("Só Hoje", "So Hoje"))
        assertTrue(same("Song (feat. Guest)", "Song", "Song (Official Audio)"))
        assertTrue(same("Song", "Song", artist = "AC/DC, Guest", otherArtist = "AC_DC"))
        assertTrue(same("Song", "Song", otherDurationSec = 202))
    }

    @Test
    fun `another version, part or artist is another recording`() {
        assertFalse(same("Song", "Song (Live)"))
        assertFalse(same("Song", "Song - 2011 Remaster"))
        assertFalse(same("Song (Explicit)", "Song (Clean)"))
        assertFalse(same("Suite (Part 1)", "Suite (Part 2)"))
        assertFalse(same("Song", "Song", otherArtist = "Someone Else"))
        // A etiqueta diz "Song", mas o arquivo se chama "Song (Live)": na dúvida, fica.
        assertFalse(same("Song", "Song", "Song (Live)"))
    }

    @Test
    fun `without both durations nothing is proven`() {
        assertFalse(same("Song", "Song", durationSec = null))
        assertFalse(same("Song", "Song", otherDurationSec = null))
        assertFalse(same("Song", "Song", otherDurationSec = 0))
        assertFalse(same("Song", "Song", otherDurationSec = 203))
        assertFalse(same("Song", "Song", artist = "", otherArtist = ""))
    }

    @Test
    fun `an empty file gives its place without a duration`() {
        fun entry(length: Long) = AudioEntry("Song.flac", length, mockk()) { null }

        assertTrue(SupersededCopyRules.canReplace(entry(0L), "Song", "Artist", 200) { null })
        assertFalse(SupersededCopyRules.canReplace(entry(20_000_000L), "Song", "Artist", 200) { null })
        assertTrue(SupersededCopyRules.canReplace(entry(20_000_000L), "Song", "Artist", 200) { 199 })
    }

    @Test
    fun `the new file never takes the name of a file that stays`() {
        assertEquals("Song", SupersededCopyRules.freeBaseName("Song", "flac", listOf("Song.mp3", "Other.flac")))
        assertEquals("Song (2)", SupersededCopyRules.freeBaseName("Song", "flac", listOf("SONG.flac")))
        assertEquals("Song (3)", SupersededCopyRules.freeBaseName("Song", "flac", listOf("Song.flac", "Song (2).flac")))
    }
}
