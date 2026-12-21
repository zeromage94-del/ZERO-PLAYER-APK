package re.muwmix.yuma.flaccore.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackQueryTest {

    @Test
    fun `with ISRC — isrc first then full artist title`() {
        val query = TrackQuery(artist = "Artist", title = "Title", isrc = "USRC123")
        assertEquals(listOf("USRC123", "Artist Title"), query.searchTerms())
    }

    @Test
    fun `multi-artist with ISRC — isrc, full, primary`() {
        val query = TrackQuery(artist = "Artist1, Artist2", title = "Title", isrc = "USRC123")
        assertEquals(
            listOf("USRC123", "Artist1, Artist2 Title", "Artist1 Title"),
            query.searchTerms(),
        )
    }

    @Test
    fun `without ISRC — full artist title only`() {
        val query = TrackQuery(artist = "Artist", title = "Title")
        assertEquals(listOf("Artist Title"), query.searchTerms())
    }

    @Test
    fun `blank ISRC treated as absent`() {
        val query = TrackQuery(artist = "Artist", title = "Title", isrc = "  ")
        assertEquals(listOf("Artist Title"), query.searchTerms())
    }

    @Test
    fun `multi-artist without ISRC — full and primary`() {
        val query = TrackQuery(artist = "Artist1, Artist2", title = "Title")
        assertEquals(
            listOf("Artist1, Artist2 Title", "Artist1 Title"),
            query.searchTerms(),
        )
    }

    @Test
    fun `single artist with comma in name — no duplicate fallback`() {
        val query = TrackQuery(artist = "Tyler, The Creator", title = "See You Again")
        val terms = query.searchTerms()
        assertEquals(
            listOf("Tyler, The Creator See You Again", "Tyler See You Again"),
            terms,
        )
    }

    @Test
    fun `duplicates are removed`() {
        val query = TrackQuery(artist = "Solo", title = "Track", isrc = "Solo Track")
        assertEquals(listOf("Solo Track"), query.searchTerms())
    }

    @Test
    fun `roman part numbers are also searched as plain numbers`() {
        assertEquals(
            listOf(
                "Pink Floyd Shine On You Crazy Diamond (Pts. I-V)",
                "Pink Floyd Shine On You Crazy Diamond (Pts. 1-5)",
                "Pink Floyd Shine On You Crazy Diamond",
            ),
            TrackQuery(artist = "Pink Floyd", title = "Shine On You Crazy Diamond (Pts. I-V)").searchTerms(),
        )
    }

    @Test
    fun `benign edition and soundtrack suffixes append cleaned fallback term`() {
        val remaster = TrackQuery(artist = "Slipknot", title = "Psychosocial - 2012 Remaster")
        assertEquals(
            listOf("Slipknot Psychosocial - 2012 Remaster", "Slipknot Psychosocial"),
            remaster.searchTerms(),
        )

        val soundtrack = TrackQuery(
            artist = "Kendrick Lamar, SZA",
            title = "All The Stars (with SZA) - From \"Black Panther: The Album\"",
        )
        assertEquals(
            listOf(
                "Kendrick Lamar, SZA All The Stars (with SZA) - From \"Black Panther: The Album\"",
                "Kendrick Lamar All The Stars (with SZA) - From \"Black Panther: The Album\"",
                "Kendrick Lamar All The Stars",
            ),
            soundtrack.searchTerms(),
        )
    }

    @Test
    fun `portuguese part credit from YouTube Music appends cleaned fallback term`() {
        assertEquals(
            listOf(
                "Wiz Khalifa, Snoop Dogg Young, Wild & Free (part. Bruno Mars)",
                "Wiz Khalifa Young, Wild & Free (part. Bruno Mars)",
                "Wiz Khalifa Young, Wild & Free",
            ),
            TrackQuery(artist = "Wiz Khalifa, Snoop Dogg", title = "Young, Wild & Free (part. Bruno Mars)").searchTerms(),
        )
        // "Partita" não é crédito: o título fica como está; só o último recurso tira os parênteses.
        assertEquals(
            listOf("Bach Partita (Partita No. 2)", "Bach Partita"),
            TrackQuery(artist = "Bach", title = "Partita (Partita No. 2)").searchTerms(),
        )
    }

    @Test
    fun `normalized title drops featurings, remaster suffixes and bracket tags`() {
        assertEquals("Young, Wild & Free", TrackQuery.normalizedTitle("Young, Wild & Free (part. Bruno Mars)"))
        assertEquals("Fall in Love", TrackQuery.normalizedTitle("Fall in Love (feat. Gus Dapperton)"))
        assertEquals("Song", TrackQuery.normalizedTitle("Song (ft. Someone)"))
        assertEquals("Hino", TrackQuery.normalizedTitle("Hino [Rádio]"))
        assertEquals("Hey Jude", TrackQuery.normalizedTitle("Hey Jude - 2004 Remaster"))
        assertEquals("Sweater Weather", TrackQuery.normalizedTitle("Sweater Weather (Slowed + Reverb)"))
        assertEquals("Plain", TrackQuery.normalizedTitle("Plain"))
    }

    @Test
    fun `bracket tags that are not benign add a last search term without them`() {
        val query = TrackQuery(artist = "Artist", title = "Sweater Weather (Slowed + Reverb)")
        val terms = query.searchTerms()
        assertEquals("Artist Sweater Weather (Slowed + Reverb)", terms.first())
        assertEquals("Artist Sweater Weather", terms.last())
    }
}
