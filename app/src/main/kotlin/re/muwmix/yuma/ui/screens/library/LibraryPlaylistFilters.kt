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
 * Playlists do Spotify da conta que entram na lista: respeita o filtro e a busca, e tira as que já
 * têm uma cópia no app ([copiedSpotifyIds]), para a mesma playlist não aparecer duas vezes.
 */
internal fun visibleSpotifyLibraryPlaylists(
    playlists: List<SpotifyPlaylist>,
    filter: PlaylistSourceFilter,
    query: String,
    copiedSpotifyIds: Set<String>,
): List<SpotifyPlaylist> {
    if (filter == PlaylistSourceFilter.APP) return emptyList()
    return playlists.filter { playlist ->
        playlist.id.isNotBlank() &&
            playlist.id !in copiedSpotifyIds &&
            matchesPlaylistQuery(playlist.name, query)
    }
}

/**
 * Ids do Spotify das playlists que já existem no app: o espelho da sincronização guarda o id em
 * `spotifyId`, e a cópia editável ("Pessoal") guarda em `spotifySourceId`. As duas contam.
 */
internal fun copiedSpotifyPlaylistIds(playlists: List<PlaylistEntity>): Set<String> =
    playlists.flatMap { listOfNotNull(it.spotifyId, it.spotifySourceId) }.filterTo(hashSetOf()) { it.isNotBlank() }
