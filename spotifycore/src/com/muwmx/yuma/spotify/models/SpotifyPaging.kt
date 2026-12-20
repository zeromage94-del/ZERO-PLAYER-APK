/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.models

import kotlinx.serialization.Serializable

@Serializable
data class SpotifyPaging<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
    val limit: Int = 20,
    val offset: Int = 0,
    val next: String? = null,
    val previous: String? = null,
    val href: String? = null,
    /**
     * Itens que a página trouxe antes de descartar os ilegíveis (faixa removida/indisponível). É
     * quanto o offset deve andar: usar `items.size` pula ou repete faixas e encerra a leitura cedo.
     * null quando a fonte não descarta nada.
     */
    val rawItemCount: Int? = null,
)
