/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.innertube.pages

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.innertube.models.MusicCardShelfRenderer
import re.muwmix.yuma.innertube.models.SongItem

/** Formato real da busca por "nirvana" (22/12/2026): as músicas do cartão do artista vêm sem o nome dele. */
class SearchCardShelfTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun card(songMetadata: String) =
        json.decodeFromString<MusicCardShelfRenderer>(
            """
            {"title":{"runs":[{"text":"Nirvana"}]},"subtitle":{"runs":[{"text":"Artista"}]},
             "thumbnail":{},"buttons":[],
             "onTap":{"browseEndpoint":{"browseId":"UCnirvana","browseEndpointContextSupportedConfigs":
               {"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}},
             "contents":[{"musicResponsiveListItemRenderer":{
               "playlistItemData":{"videoId":"hTWKbfoikeg"},
               "navigationEndpoint":{"watchEndpoint":{"videoId":"hTWKbfoikeg"}},
               "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://example.com/a.jpg","width":60,"height":60}]}}},
               "flexColumns":[
                 {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Smells Like Teen Spirit"}]}}},
                 {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$songMetadata]}}},
                 {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Tocou 3,1 bi vezes"}]}}}]}}]}
            """.trimIndent(),
        )

    private fun song(songMetadata: String) = SearchSummaryPage.cardShelfItems(card(songMetadata)).single() as SongItem

    @Test
    fun songWithoutArtist_takesTheCardArtistInsteadOfTheDuration() {
        val song = song("""{"text":"Música"},{"text":" • "},{"text":"5:02"}""")

        assertEquals(listOf("Nirvana" to "UCnirvana"), song.artists.map { it.name to it.id })
        assertEquals(302, song.duration)
        assertEquals("Tocou 3,1 bi vezes", song.viewCountText)
    }

    @Test
    fun songWithItsOwnArtist_keepsIt() {
        val song = song("""{"text":"Música"},{"text":" • "},{"text":"Elbosco"},{"text":" • "},{"text":"4:10"}""")

        assertEquals(listOf("Elbosco"), song.artists.map { it.name })
        assertEquals(250, song.duration)
    }
}
