/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.spotify

import moe.rukamori.archivetune.spotify.models.SpotifyHomeFeedItem
import moe.rukamori.archivetune.spotify.models.SpotifyHomeFeedSection
import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifyHomeSectionMapperTest {
    private fun playlist(
        id: String,
        count: Int,
    ) = SpotifyHomeFeedItem.Playlist(
        uri = "spotify:playlist:$id",
        id = id,
        name = id,
        description = null,
        format = null,
        totalCount = count,
        imageUrl = null,
        extractedColorHex = null,
        ownerName = "Spotify",
        madeForUsername = null,
    )

    @Test
    fun aPlaylistWithoutACountIsNotShownAsEmpty() {
        val section =
            convertHomeSection(
                SpotifyHomeFeedSection(
                    sectionUri = "",
                    title = "Mixes",
                    typename = "HomeGenericSectionData",
                    totalCount = 2,
                    items = listOf(playlist("mix", 0), playlist("top", 50)),
                ),
            )

        assertEquals(listOf(null, 50), section?.playlists?.map { it.tracks?.total })
    }
}
