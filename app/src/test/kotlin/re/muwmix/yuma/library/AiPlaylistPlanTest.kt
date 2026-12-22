package re.muwmix.yuma.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.SongItem

class AiPlaylistPlanTest {
    private fun song(
        title: String,
        vararg artists: String,
        duration: Int? = 180,
    ) = SongItem(
        id = title,
        title = title,
        artists = artists.map { Artist(name = it, id = null) },
        duration = duration,
        thumbnail = "",
    )

    @Test
    fun `reads the plan and drops incomplete and repeated songs`() {
        val plan =
            parseAiPlaylistPlan(
                """
                ```json
                {"name":"Estrada","minutes":120,"count":null,"songs":[
                  {"title":"Evidências","artist":"Chitãozinho & Xororó"},
                  {"title":"evidencias","artist":"Chitaozinho e Xororo"},
                  {"title":"Infiel","artist":"Marília Mendonça"},
                  {"title":"Sem artista"}]}
                ```
                """.trimIndent(),
            )!!
        assertEquals("Estrada", plan.name)
        assertEquals(120, plan.minutes)
        assertNull(plan.count)
        assertEquals(2, plan.songs.size)
    }

    @Test
    fun `answer without songs is not a plan`() {
        assertNull(parseAiPlaylistPlan("Desculpe, não consigo."))
        assertNull(parseAiPlaylistPlan("""{"name":"x","songs":[]}"""))
    }

    @Test
    fun `search result must be the suggested song`() {
        val suggested = AiPlaylistSong("Ate Voce Voltar", "Henrique & Juliano")
        assertTrue(song("Até Você Voltar (Ao Vivo)", "Henrique & Juliano").isSuggested(suggested))
        assertTrue(song("Até Você Voltar", "Henrique & Juliano").isSuggested(suggested.copy(artist = "Henrique e Juliano")))
        assertFalse(song("Até Você Voltar", "Outra Dupla").isSuggested(suggested))
        assertFalse(song("Cuida Bem Dela", "Henrique & Juliano").isSuggested(suggested))
        assertFalse(song("Banana", "Artista").isSuggested(AiPlaylistSong("Ana", "Artista")))
    }

    @Test
    fun `missing songs are replaced by others of the same artists without repeating a song`() {
        val plan = AiPlaylistPlan("n", emptyList(), minutes = null, count = 4)
        val infiel = song("Infiel (Ao Vivo)", "Marília Mendonça")
        val supera = song("Supera", "Marília Mendonça")
        val found =
            listOf(
                FoundSongs(infiel, listOf(infiel, song("Infiel - Acústico", "Marília Mendonça"), supera)),
                FoundSongs(null, listOf(song("Balada", "Gusttavo Lima"), song("Retrovisor", "Gusttavo Lima"))),
            )
        assertEquals(
            listOf("Infiel (Ao Vivo)", "Balada", "Retrovisor", "Supera"),
            pickSongs(found, plan).map { it.title },
        )
        // Com as sugestões bastando, nada é acrescentado.
        assertEquals(listOf(infiel), pickSongs(found, plan.copy(count = 1)))
    }

    @Test
    fun `duration and count of the request limit the playlist`() {
        val songs = (1..100).map { song("Song $it", "Artist") }
        fun plan(minutes: Int? = null, count: Int? = null) = AiPlaylistPlan("n", emptyList(), minutes, count)
        assertEquals(40, trimToRequest(songs, plan(minutes = 120)).size)
        assertEquals(10, trimToRequest(songs, plan(count = 10)).size)
        assertEquals(30, trimToRequest(songs, plan()).size)
        assertEquals(3, trimToRequest(songs.take(3), plan(minutes = 120)).size)
        // A busca para no ponto exato em que a playlist fica completa.
        for ((plan, needed) in listOf(plan(minutes = 120) to 40, plan(count = 10) to 10, plan() to 30)) {
            assertFalse(plan.isFilledBy(songs.take(needed - 1)))
            assertTrue(plan.isFilledBy(songs.take(needed)))
        }
    }
}
