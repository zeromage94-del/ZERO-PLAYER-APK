/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.home

import re.muwmix.yuma.innertube.pages.HomePage
import re.muwmix.yuma.spotify.SectionType
import re.muwmix.yuma.spotify.SpotifyHomeSection

private const val MIXED_FOR_YOU_BROWSE_ID = "FEmusic_mixed_for_you"

/** A seção "Mixes para você" do YouTube Music, que sobe para perto do topo do Início. */
internal fun HomePage.mixesSection(): HomePage.Section? =
    sections.firstOrNull { it.endpoint?.browseId == MIXED_FOR_YOU_BROWSE_ID && it.items.isNotEmpty() }

/**
 * As playlists que o Spotify montou para a conta abrem a lista; o resto fica na ordem recebida.
 * O índice é o da lista original: ele identifica o download de cada seção.
 */
internal fun arrangeSpotifySections(sections: List<SpotifyHomeSection>): List<IndexedValue<SpotifyHomeSection>> {
    val indexed = sections.withIndex().toList()
    val first = indexed.firstOrNull { it.value.type == SectionType.PLAYLISTS } ?: return indexed
    return listOf(first) + (indexed - first)
}
