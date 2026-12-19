package moe.rukamori.archivetune.lyrics.language

import moe.rukamori.archivetune.lyrics.model.LyricsEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderTranslationLanguageTest {

    private val spanishOnly =
        LyricsEntry(
            time = 0L,
            text = "Cause sometimes you just feel tired",
            providerTranslationText = "Porque a veces simplemente te sientes cansado",
            providerTranslations = mapOf("es" to "Porque a veces simplemente te sientes cansado"),
        )

    @Test
    fun `does not show a provider translation in another language`() {
        assertNull(Romanizer.providedTranslationTextForEntry(spanishOnly, "pt-BR"))
    }

    @Test
    fun `shows the provider translation in the requested language`() {
        assertEquals(
            "Porque a veces simplemente te sientes cansado",
            Romanizer.providedTranslationTextForEntry(spanishOnly, "es-ES"),
        )
    }

    @Test
    fun `without a requested language keeps the provider translation`() {
        assertEquals(
            "Porque a veces simplemente te sientes cansado",
            Romanizer.providedTranslationTextForEntry(spanishOnly),
        )
    }
}
