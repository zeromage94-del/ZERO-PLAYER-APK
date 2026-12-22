package re.muwmix.yuma.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.SongItem

class DiscoverUnheardUseCaseTest {
    private fun item(
        id: String,
        title: String = id,
        artist: String = "artist $id",
    ) = SongItem(id = id, title = title, artists = listOf(Artist(artist, null)), thumbnail = "")

    private fun known(
        id: String,
        title: String,
        artist: String,
    ) = Song(
        song = SongEntity(id = id, title = title),
        artists = listOf(ArtistEntity(id = "a", name = artist)),
    )

    @Test
    fun `heard songs stay out even under another id or edition`() {
        val picked =
            DiscoverUnheardUseCase.pickUnheard(
                related = listOf(
                    listOf(
                        item("heard"),
                        item("clip", "Águas de Março (Official Video)", "Elis Regina"),
                        item("new", "Como Nossos Pais", "Elis Regina"),
                    ),
                ),
                known = listOf(known("heard", "x", "y"), known("album", "Aguas de marco", "Elis Regina")),
                count = 10,
            )
        assertEquals(listOf("new"), picked.map { it.id })
    }

    @Test
    fun `seeds take turns and one artist cannot fill the queue`() {
        val a = (1..6).map { item("a$it", artist = "same") }
        val b = (1..2).map { item("b$it") }
        assertEquals(
            listOf("a1", "b1", "a2", "b2", "a3"),
            DiscoverUnheardUseCase.pickUnheard(listOf(a, b), emptyList(), 10).map { it.id },
        )
        assertEquals(2, DiscoverUnheardUseCase.pickUnheard(listOf(a, b), emptyList(), 2).size)
    }

    @Test
    fun `only YouTube ids are used as starting points and never twice`() {
        val yt = known("dQw4w9WgXcQ", "a", "b")
        val seeds = DiscoverUnheardUseCase.pickSeeds(listOf(yt, known("spotify:1", "c", "d")), listOf(yt), listOf(yt))
        assertEquals(listOf("dQw4w9WgXcQ"), seeds)
        assertTrue(DiscoverUnheardUseCase.pickSeeds(emptyList(), emptyList(), emptyList()).isEmpty())
    }
}
