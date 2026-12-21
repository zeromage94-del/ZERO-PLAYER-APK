/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import re.muwmix.yuma.spotify.models.SpotifyTrack

/** Ordem das curtidas do Spotify; [ADDED] é a ordem da própria API (mais recente primeiro). */
enum class SpotifyLikedSortType { ADDED, NAME, ARTIST, ALBUM }

/** Ordena sem mexer na lista original; nomes iguais mantêm a ordem em que foram curtidos. */
fun sortSpotifyLikedTracks(
    tracks: List<SpotifyTrack>,
    sortType: SpotifyLikedSortType,
    descending: Boolean,
): List<SpotifyTrack> {
    val ordered =
        when (sortType) {
            // A API já entrega da curtida mais nova para a mais antiga: decrescente é a ordem dela.
            SpotifyLikedSortType.ADDED -> return if (descending) tracks else tracks.asReversed().toList()
            SpotifyLikedSortType.NAME -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            SpotifyLikedSortType.ARTIST ->
                tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.artists.firstOrNull()?.name.orEmpty() })
            SpotifyLikedSortType.ALBUM ->
                tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.album?.name.orEmpty() })
        }
    return if (descending) ordered.asReversed().toList() else ordered
}
