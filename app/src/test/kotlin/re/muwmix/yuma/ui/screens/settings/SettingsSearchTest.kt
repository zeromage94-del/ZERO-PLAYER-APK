/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val entries =
        listOf(
            entry("Romanizar letras em japonês", "Letras"),
            entry("Tamanho do texto das letras", "Letras"),
            entry("Limpar cache de músicas", "Armazenamento"),
            entry("Áudio Puro", "Player e áudio"),
            entry("Equalizador", "Audio Lab"),
            entry("Baixar só no Wi-Fi", "Downloads"),
        )

    @Test
    fun `accents and case do not matter`() {
        assertEquals(listOf("Áudio Puro"), titles("audio puro"))
        assertEquals(listOf("Romanizar letras em japonês"), titles("JAPONES"))
    }

    @Test
    fun `hyphens do not matter`() {
        listOf("wifi", "wi-fi", "WI FI").forEach { assertEquals(it, listOf("Baixar só no Wi-Fi"), titles(it)) }
    }

    @Test
    fun `every word has to match, in any order`() {
        assertEquals(listOf("Limpar cache de músicas"), titles("musica limpar"))
        assertEquals(emptyList<String>(), titles("limpar equalizador"))
    }

    @Test
    fun `the screen name helps but is not enough by itself`() {
        assertEquals(listOf("Limpar cache de músicas"), titles("armazenamento cache"))
        assertEquals(emptyList<String>(), titles("armazenamento"))
    }

    @Test
    fun `an empty search finds nothing`() {
        assertEquals(emptyList<String>(), titles("   "))
    }

    @Test
    fun `no option is listed twice on the same screen`() {
        SettingsSearchIndex.forEach { assertEquals(it.route, it.optionRes.size, it.optionRes.toSet().size) }
        assertTrue(SettingsSearchIndex.groupBy { it.route }.all { it.value.size == 1 })
    }

    private fun titles(query: String) = entries.matching(query).map { it.title }

    private fun entry(
        title: String,
        screen: String,
    ) = SettingsSearchEntry(title = title, screen = screen, route = screen, iconRes = 0)
}
