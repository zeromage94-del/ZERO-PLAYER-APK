package moe.rukamori.archivetune.flaccore.match

import org.junit.Assert.assertEquals
import org.junit.Test

class TitlePartsTest {
    @Test
    fun `reads the part number in any common spelling`() {
        assertEquals(listOf(6, 9), TitleParts.of("Shine On You Crazy Diamond (Pts. VI-IX)"))
        assertEquals(listOf(2), TitleParts.of("Another Brick in the Wall, Pt. 2"))
        assertEquals(listOf(1, 2), TitleParts.of("Medley (Parte 1 e 2)"))
        assertEquals(listOf(3), TitleParts.of("Mixtape Vol. III"))
        assertEquals(listOf(4), TitleParts.of("Capítulo 4"))
    }

    @Test
    fun `ordinary words are not part numbers`() {
        assertEquals(emptyList<Int>(), TitleParts.of("Part in Me"))
        assertEquals(emptyList<Int>(), TitleParts.of("Song (part. Ivete)"))
        assertEquals(emptyList<Int>(), TitleParts.of("Apartment 5"))
        assertEquals(emptyList<Int>(), TitleParts.of("Act Naturally"))
    }
}
