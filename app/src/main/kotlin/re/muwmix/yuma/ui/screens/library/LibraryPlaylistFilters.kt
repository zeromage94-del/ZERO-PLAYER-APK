/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.spotify.models.SpotifyPlaylist

/** De onde vêm as playlists mostradas na aba Playlists da Biblioteca. */
enum class PlaylistSourceFilter { ALL, APP, SPOTIFY }

/** Nome bate com a busca (ignora maiúsculas e espaços nas pontas; busca vazia aceita tudo). */
internal fun matchesPlaylistQuery(name: String, query: String): Boolean {
    val trimmed = query.trim()
    return trimmed.isEmpty() || name.contains(trimmed, ignoreCase = true)
}

/**
 * Playlists do Spotify da conta que entram na lista: respeita o filtro e a busca e, em "Todas", tira
 * as que já têm uma cópia no app ([copiedSpotifyIds]), para a mesma playlist não aparecer duas vezes.
 */
internal fun visibleSpotifyLibraryPlaylists(
    playlists: List<SpotifyPlaylist>,
    filter: PlaylistSourceFilter,
    query: String,
    copiedSpotifyIds: Set<String>,
): List<SpotifyPlaylist> {
    if (filter == PlaylistSourceFilter.APP) return emptyList()
    // No filtro "Spotify" a cópia do app não aparece, então a playlist do Spotify fica.
    val hideCopied = filter == PlaylistSourceFilter.ALL
    return playlists.filter { playlist ->
        playlist.id.isNotBlank() &&
            !(hideCopied && playlist.id in copiedSpotifyIds) &&
            matchesPlaylistQuery(playlist.name, query)
    }
}

/**
 * Ids do Spotify das playlists que já existem no app: o espelho da sincronização guarda o id em
 * `spotifyId`, e a cópia editável ("Pessoal") guarda em `spotifySourceId`. As duas contam.
 */
internal fun copiedSpotifyPlaylistIds(playlists: List<PlaylistEntity>): Set<String> =
    playlists.flatMap { listOfNotNull(it.spotifyId, it.spotifySourceId) }.filterTo(hashSetOf()) { it.isNotBlank() }

/**
 * Tira o espelho sincronizado de uma playlist do Spotify (`spotifyId`) quando o app também tem a cópia
 * editável dela ("Pessoal", `spotifySourceId`): a mesma playlist aparece uma vez só, como a cópia.
 */
internal fun <T> withoutSpotifyMirrorsOfCopies(
    items: List<T>,
    entity: (T) -> PlaylistEntity,
): List<T> {
    val copiedIds = items.mapNotNullTo(hashSetOf()) { entity(it).spotifySourceId?.takeIf(String::isNotBlank) }
    if (copiedIds.isEmpty()) return items
    return items.filterNot { item ->
        val playlist = entity(item)
        playlist.browseId == null && playlist.spotifyId != null && playlist.spotifyId in copiedIds
    }
}
