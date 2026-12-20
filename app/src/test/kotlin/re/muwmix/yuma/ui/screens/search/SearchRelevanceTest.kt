package re.muwmix.yuma.ui.screens.search

import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.SongItem

class SearchRelevanceTest {
    private fun song(
        id: String,
        title: String,
        artist: String,
    ) = SongItem(id = id, title = title, artists = listOf(Artist(name = artist, id = null)), thumbnail = "")

    @Test
    fun `exact song match moves ahead of personalized top card`() {
        val items =
            listOf(
                song("a", "Se Fiquei Esperando Meu Amor Passar", "Legiao Urbana"),
                song("b", "Legião Urbana - Tempo Perdido (Ao Vivo Especial)", "Musicalidade"),
                song("c", "Índios", "Legião Urbana"),
                song("d", "Tempo Perdido", "Legião Urbana"),
            )

        val ranked = SearchRelevance.rank("tempo perdido legiao urbana", items)

        assertEquals(listOf("d", "b", "a", "c"), ranked.map { it.id })
    }

    @Test
    fun `ties keep the order returned by YouTube`() {
        val items =
            listOf(
                song("weeknd", "Blinding Lights", "The Weeknd"),
                song("loi", "Blinding Lights", "Loi"),
            )

        val ranked = SearchRelevance.rank("blinding lights", items)

        assertEquals(listOf("weeknd", "loi"), ranked.map { it.id })
    }

    @Test
    fun `blank query keeps original order`() {
        val items = listOf(song("x", "B", "Y"), song("z", "A", "W"))

        assertEquals(items, SearchRelevance.rank("  ", items))
    }

    @Test
    fun `tokenize strips accents and punctuation`() {
        assertEquals(setOf("legiao", "urbana", "indios"), SearchRelevance.tokenize("Legião Urbana - Índios!"))
    }
}
