package re.muwmix.yuma.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.spotify.api.SpotifyArtistOverview
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import java.time.LocalDate

class SpotifyFromListeningTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val min = 60_000L

    private fun overview(
        name: String,
        related: List<String> = emptyList(),
        albums: List<Pair<String, String>> = emptyList(),
    ) = SpotifyArtistOverview(
        artist = SpotifyArtist(id = name, name = name),
        relatedArtists = related.map { SpotifyArtist(id = it, name = it) },
        albums = albums.map { (id, date) -> SpotifyAlbum(id = id, name = id, releaseDate = date) },
    )

    @Test
    fun `who was played lately comes first and a few minutes do not count`() {
        val longer = listOf("Old" to 60 * min, "Now" to 40 * min, "Passing" to 9 * min, "" to 90 * min)
        assertEquals(listOf("Now", "Old"), SpotifyFromListening.rank(listOf("Now" to 30 * min), longer))
    }

    @Test
    fun `the same artist from YouTube and Spotify counts once with both times`() {
        val longer = listOf("Foster The People" to 8 * min, "Other" to 11 * min, "Foster the People" to 4 * min)
        assertEquals(listOf("Foster The People", "Other"), SpotifyFromListening.rank(emptyList(), longer))
    }

    @Test
    fun `releases are recent, newest first, and need a real date`() {
        val rows =
            SpotifyFromListening.sections(
                listOf(
                    overview("A", albums = listOf("sep" to "2026-09-10T00:00:00Z", "old" to "2025-01-01T00:00:00Z", "year" to "2026")),
                    overview("B", albums = listOf("dec" to "2026-12-01T00:00:00Z", "nov" to "2026-11-01", "dec" to "2026-12-01T00:00:00Z")),
                ),
                emptyList(),
                today,
            )
        assertEquals(listOf("dec", "nov", "sep"), rows.single().albums.map { it.id })
    }

    @Test
    fun `similar artists leave out who is already heard`() {
        val rows = SpotifyFromListening.sections(listOf(overview("A", related = listOf("B", "C", "D", "E"))), listOf("a", "b"), today)
        assertEquals(SpotifyFromListening.SIMILAR_PREFIX + "A", rows.single().title)
        assertEquals(listOf("C", "D", "E"), rows.single().artists.map { it.name })
    }

    @Test
    fun `too little gives no row`() {
        assertTrue(SpotifyFromListening.sections(emptyList(), emptyList(), today).isEmpty())
        assertTrue(SpotifyFromListening.sections(listOf(overview("A", related = listOf("B", "C"))), emptyList(), today).isEmpty())
    }

    @Test
    fun `rows go after the first two and are replaced, not repeated`() {
        fun section(title: String) = SpotifyHomeSection(title, SectionType.ALBUMS)
        val feed = listOf(section("one"), section("two"), section("three"))
        val once = SpotifyFromListening.place(feed, listOf(section(SpotifyFromListening.NEW_RELEASES)))
        assertEquals(listOf("one", "two", SpotifyFromListening.NEW_RELEASES, "three"), once.map { it.title })
        assertEquals(once, SpotifyFromListening.place(once, listOf(section(SpotifyFromListening.NEW_RELEASES))))
    }
}
