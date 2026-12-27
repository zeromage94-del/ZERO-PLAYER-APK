/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import re.muwmix.yuma.innertube.models.BrowseEndpoint
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.pages.HomePage
import re.muwmix.yuma.spotify.SectionType
import re.muwmix.yuma.spotify.SpotifyHomeSection

class HomeSectionsTest {
    @Test
    fun mixes_areFoundByTheirPageAndNotByTheTranslatedTitle() {
        val mixes = section("Mixes para você", "FEmusic_mixed_for_you", listOf(playlist))
        val page = HomePage(chips = null, sections = listOf(section("Mixes", "FEmusic_charts", listOf(playlist)), mixes))

        assertSame(mixes, page.mixesSection())
    }

    @Test
    fun mixes_withoutItems_stayOut() {
        val page = HomePage(chips = null, sections = listOf(section("Mixes para você", "FEmusic_mixed_for_you", emptyList())))

        assertNull(page.mixesSection())
    }

    @Test
    fun spotify_firstPlaylistsOpenTheHome_andKeepTheirOriginalIndex() {
        val arranged = arrangeSpotifySections(
            listOf(spotify("tracks", SectionType.TRACKS), spotify("albums", SectionType.ALBUMS), spotify("made", SectionType.PLAYLISTS), spotify("more", SectionType.PLAYLISTS)),
        )

        assertEquals(listOf("made", "tracks", "albums", "more"), arranged.map { it.value.title })
        assertEquals(listOf(2, 0, 1, 3), arranged.map { it.index })
    }

    @Test
    fun spotify_withoutPlaylists_keepsTheOrder() {
        val arranged = arrangeSpotifySections(listOf(spotify("tracks", SectionType.TRACKS), spotify("artists", SectionType.ARTISTS)))

        assertEquals(listOf("tracks", "artists"), arranged.map { it.value.title })
    }

    private val playlist =
        PlaylistItem(
            id = "RDTMAK",
            title = "Mix",
            author = null,
            songCountText = null,
            thumbnail = null,
            playEndpoint = null,
            shuffleEndpoint = null,
            radioEndpoint = null,
        )

    private fun section(title: String, browseId: String, items: List<PlaylistItem>) =
        HomePage.Section(title = title, label = null, thumbnail = null, endpoint = BrowseEndpoint(browseId), items = items)

    private fun spotify(title: String, type: SectionType) = SpotifyHomeSection(title = title, type = type)
}
