package re.muwmix.yuma.artist

import re.muwmix.yuma.extensions.filterBlockedArtists
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.BrowseEndpoint
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.pages.ArtistItemsContinuationPage
import re.muwmix.yuma.innertube.pages.ArtistPage
import re.muwmix.yuma.innertube.pages.ArtistSection
import re.muwmix.yuma.innertube.pages.ArtistSectionLayout

/** Um artista muito grande não pode virar um pedido sem fim. */
internal const val MAX_ARTIST_SONGS = 1_000

/** A seção "Principais músicas" da página do artista. */
fun ArtistPage.songsSection(): ArtistSection? =
    sections.firstOrNull { section ->
        section.layout == ArtistSectionLayout.LIST && section.items.isNotEmpty() && section.items.all { it is SongItem }
    }

/** Todas as músicas do "ver tudo" do artista. Uma página que falha sobe como erro: lista pela metade não baixa calada. */
suspend fun loadArtistSongs(
    endpoint: BrowseEndpoint,
    hideExplicit: Boolean,
    blockedArtistIds: Set<String>,
): List<SongItem> {
    val first = YouTube.artistItems(endpoint).getOrThrow()
    return completeArtistSongs(first.items, first.continuation, hideExplicit, blockedArtistIds) {
        YouTube.artistItemsContinuation(it).getOrThrow()
    }
}

/** O mesmo a partir de uma lista que já está na tela. */
internal suspend fun completeArtistSongs(
    loaded: List<YTItem>,
    continuation: String?,
    hideExplicit: Boolean,
    blockedArtistIds: Set<String>,
    next: suspend (String) -> ArtistItemsContinuationPage,
): List<SongItem> {
    val songs = LinkedHashMap<String, SongItem>()

    fun add(items: List<YTItem>) {
        items
            .filterIsInstance<SongItem>()
            .filterExplicit(hideExplicit)
            .filterBlockedArtists(blockedArtistIds)
            .forEach { songs.putIfAbsent(it.id, it) }
    }
    add(loaded)
    val seen = HashSet<String>()
    var token = continuation
    while (token != null && seen.add(token) && songs.size < MAX_ARTIST_SONGS) {
        val page = next(token)
        add(page.items)
        token = page.continuation
    }
    return songs.values.take(MAX_ARTIST_SONGS)
}
