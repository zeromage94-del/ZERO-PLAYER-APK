/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.BrowseEndpoint
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.pages.ArtistPage
import re.muwmix.yuma.innertube.pages.ArtistSection
import re.muwmix.yuma.innertube.pages.ArtistSectionLayout
import re.muwmix.yuma.db.entities.Artist as LibraryArtist

class ArtistUiStateTest {
    private fun song(id: String) = SongItem(id = id, title = "Song $id", artists = emptyList(), thumbnail = "")

    private fun album(
        id: String,
        year: Int?,
    ) = AlbumItem(browseId = id, playlistId = "PL$id", title = "Album $id", artists = null, year = year, thumbnail = "")

    private fun section(
        items: List<YTItem>,
        layout: ArtistSectionLayout = ArtistSectionLayout.GRID,
        moreEndpoint: BrowseEndpoint? = null,
    ) = ArtistSection(title = "Section", items = items, moreEndpoint = moreEndpoint, layout = layout)

    private fun page(vararg sections: ArtistSection) =
        ArtistPage(
            artist = ArtistItem(id = "UC1", title = "Online name", thumbnail = null, shuffleEndpoint = null, radioEndpoint = null),
            sections = sections.toList(),
            description = null,
        )

    private fun saved(isLocal: Boolean = false) =
        LibraryArtist(ArtistEntity(id = "UC1", name = "Saved name", isLocal = isLocal), songCount = 0)

    @Test
    fun `the latest release is the one from the newest year in any section`() {
        val page = page(section(listOf(album("a", 2019), album("b", 2021))), section(listOf(album("c", 2024), album("d", 2023))))
        assertEquals("c", findArtistLatestRelease(page)?.id)
    }

    @Test
    fun `the order of YouTube Music breaks a tie`() {
        val page = page(section(listOf(album("a", 2026), album("b", 2026))), section(listOf(album("c", 2026))))
        assertEquals("a", findArtistLatestRelease(page)?.id)
    }

    @Test
    fun `without years the first album is shown`() {
        assertEquals("a", findArtistLatestRelease(page(section(listOf(album("a", null), album("b", null)))))?.id)
    }

    @Test
    fun `a popular song is never called a release`() {
        assertNull(findArtistLatestRelease(page(section(listOf(song("1")), ArtistSectionLayout.LIST))))
        assertNull(findArtistLatestRelease(null))
    }

    @Test
    fun `top songs come once each and only from the song list`() {
        val state =
            ArtistUiState(
                artistPage =
                    page(
                        section(listOf(album("a", 2020), song("video"))),
                        section(listOf(song("1"), song("2"), song("1")), ArtistSectionLayout.LIST),
                    ),
            )
        assertEquals(listOf("1", "2"), state.topSongs.map { it.id })
    }

    @Test
    fun `a list with more pages does not count as every song`() {
        val songs = listOf(song("1"))
        val whole = page(section(songs, ArtistSectionLayout.LIST))
        val partial = page(section(songs, ArtistSectionLayout.LIST, BrowseEndpoint("VL1")))
        assertTrue(ArtistUiState(artistPage = whole).showsAllSongs)
        assertFalse(ArtistUiState(artistPage = partial).showsAllSongs)
        assertTrue(ArtistUiState(artistPage = partial, showsLibrary = true).showsAllSongs)
    }

    @Test
    fun `the name comes from the page and falls back to the library`() {
        assertEquals("Online name", ArtistUiState(artistPage = page(), libraryArtist = saved()).name)
        assertEquals("Saved name", ArtistUiState(libraryArtist = saved()).name)
        assertNull(ArtistUiState().name)
    }

    @Test
    fun `the library is shown by choice or when the page fails, never empty`() {
        fun shows(
            isLocal: Boolean = false,
            hasSongs: Boolean = true,
            isChosen: Boolean = false,
            isPageFailed: Boolean = false,
        ) = showsArtistLibrary(isLocal, hasSongs, isChosen, isPageFailed)

        assertFalse(shows())
        assertTrue(shows(isChosen = true))
        assertTrue(shows(isPageFailed = true))
        assertFalse(shows(hasSongs = false, isChosen = true))
        assertFalse(shows(hasSongs = false, isPageFailed = true))
        assertTrue(shows(isLocal = true, hasSongs = false))
    }

    @Test
    fun `local and blocked are read from the saved state`() {
        assertTrue(ArtistUiState(libraryArtist = saved(isLocal = true)).isLocal)
        assertFalse(ArtistUiState(libraryArtist = saved()).isLocal)
        assertTrue(ArtistUiState(blockState = ArtistBlockState.Success(isBlocked = true)).isBlocked)
        assertFalse(ArtistUiState(blockState = ArtistBlockState.Loading).isBlocked)
    }
}
