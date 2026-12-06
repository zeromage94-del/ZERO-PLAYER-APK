package moe.rukamori.archivetune.localmedia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalAudioTagsTest {
    @Test
    fun blankTagsBecomeNull() {
        assertNull(ExternalAudioTags.clean(null))
        assertNull(ExternalAudioTags.clean("   "))
        assertEquals("Faixa", ExternalAudioTags.clean("  Faixa "))
    }

    @Test
    fun durationIsRoundedSecondsOrUnknown() {
        assertEquals(240, ExternalAudioTags.durationSeconds("240000"))
        assertEquals(3, ExternalAudioTags.durationSeconds("2600"))
        assertEquals(-1, ExternalAudioTags.durationSeconds(null))
        assertEquals(-1, ExternalAudioTags.durationSeconds("0"))
        assertEquals(-1, ExternalAudioTags.durationSeconds("abc"))
    }

    @Test
    fun artistsSplitOnlyOnRealSeparators() {
        assertEquals(listOf("AC/DC"), ExternalAudioTags.splitArtists("AC/DC"))
        assertEquals(listOf("Ana", "Bia"), ExternalAudioTags.splitArtists("Ana; Bia"))
        assertEquals(listOf("Ana", "Bia"), ExternalAudioTags.splitArtists("Ana\u0000Bia\u0000Ana"))
        assertEquals(emptyList<String>(), ExternalAudioTags.splitArtists(" "))
    }

    @Test
    fun artworkTypeComesFromTheBytes() {
        assertEquals("jpg", ExternalAudioTags.imageExtension(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)))
        assertEquals("png", ExternalAudioTags.imageExtension(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertNull(ExternalAudioTags.imageExtension(byteArrayOf(1, 2, 3)))
    }
}
