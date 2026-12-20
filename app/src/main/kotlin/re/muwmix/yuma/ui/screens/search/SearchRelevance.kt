/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import java.text.Normalizer

/**
 * Re-orders search results so the items whose title and artists match the typed query come first.
 *
 * YouTube Music personalizes the "top result" card with the account history, so an exact match
 * (e.g. "tempo perdido legiao urbana") can end up fifth behind another song of the same artist.
 * The sort is stable: items with the same score keep the order YouTube returned.
 */
internal object SearchRelevance {
    private val diacritics = Regex("\\p{Mn}+")
    private val nonAlphanumeric = Regex("[^\\p{L}\\p{N}]+")

    fun <T : YTItem> rank(
        query: String,
        items: List<T>,
    ): List<T> {
        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty() || items.size < 2) return items
        return items
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<T>> { score(queryTokens, it.value) }
                    .thenBy { it.index },
            ).map { it.value }
    }

    internal fun score(
        queryTokens: Set<String>,
        item: YTItem,
    ): Double {
        val titleTokens = tokenize(item.title)
        if (titleTokens.isEmpty()) return 0.0
        val itemTokens = titleTokens + creatorTokens(item)
        val queryCoverage = queryTokens.count { it in itemTokens }.toDouble() / queryTokens.size
        val titleInQuery = titleTokens.count { it in queryTokens }.toDouble() / titleTokens.size
        return queryCoverage * 2 + titleInQuery
    }

    internal fun tokenize(text: String): Set<String> =
        Normalizer
            .normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(diacritics, "")
            .split(nonAlphanumeric)
            .filter { it.isNotBlank() }
            .toSet()

    private fun creatorTokens(item: YTItem): Set<String> =
        when (item) {
            is SongItem -> item.artists.map { it.name }
            is AlbumItem -> item.artists.orEmpty().map { it.name }
            is PlaylistItem -> listOfNotNull(item.author?.name)
            is ArtistItem -> emptyList()
            else -> emptyList()
        }.flatMap { tokenize(it) }.toSet()
}
