package moe.rukamori.archivetune.lyrics.language

import org.junit.Assert.assertEquals
import org.junit.Test

class RomanizerSokuonTest {
    @Test
    fun sokuonInsideTheTokenDoublesTheNextConsonant() {
        assertEquals("katta", Romanizer.katakanaToRomaji("カッタ", nextKatakana = null))
        assertEquals("kitte", Romanizer.katakanaToRomaji("キッテ", nextKatakana = "ナ"))
    }

    @Test
    fun sokuonAtTheEndOfTheTokenUsesTheNextToken() {
        assertEquals("gak", Romanizer.katakanaToRomaji("ガッ", nextKatakana = "コウ"))
    }

    @Test
    fun sokuonWithoutAnyFollowingKanaIsDropped() {
        assertEquals("a", Romanizer.katakanaToRomaji("アッ", nextKatakana = null))
    }
}
