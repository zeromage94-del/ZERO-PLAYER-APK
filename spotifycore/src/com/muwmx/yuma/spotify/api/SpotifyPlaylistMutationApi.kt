/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.api

import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.Spotify.PlaylistItemRef
import re.muwmix.yuma.spotify.SpotifyGraphqlClient
import re.muwmix.yuma.spotify.arr
import re.muwmix.yuma.spotify.int
import re.muwmix.yuma.spotify.obj
import re.muwmix.yuma.spotify.runCatchingCancellable
import re.muwmix.yuma.spotify.str
import re.muwmix.yuma.spotify.models.SpotifyPlaylist

object SpotifyPlaylistMutationApi {
    suspend fun createPlaylist(
        name: String,
        description: String? = null,
        isPublic: Boolean = false,
    ): Result<SpotifyPlaylist> =
        runCatchingCancellable {
            val body =
                buildJsonObject {
                    put("name", name)
                    if (description != null) put("description", description)
                    put("public", isPublic)
                }
            SpotifyGraphqlClient.restPost<SpotifyPlaylist>("me/playlists", body = body)
        }

    suspend fun addTracksToPlaylist(
        playlistId: String,
        trackUris: List<String>,
    ): Result<Unit> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("playlistUri", "spotify:playlist:$playlistId")
                    putJsonArray("playlistItemUris") {
                        trackUris.forEach { add(it) }
                    }
                    putJsonObject("newPosition") {
                        put("moveType", "BOTTOM_OF_PLAYLIST")
                        put("fromUid", JsonNull)
                    }
                }
            SpotifyGraphqlClient.log("D", "addTracksToPlaylist: sending mutation for $playlistId with ${trackUris.size} tracks, vars=$vars")
            withTimeout(20_000L) {
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "addToPlaylist",
                    variables = vars,
                )
            }
            SpotifyGraphqlClient.log("D", "addTracksToPlaylist: added ${trackUris.size} tracks to $playlistId")
        }

    suspend fun removeTracksFromPlaylist(
        playlistId: String,
        items: List<PlaylistItemRef>,
    ): Result<Unit> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("playlistUri", "spotify:playlist:$playlistId")
                    putJsonArray("uids") {
                        items.forEach { item -> add(item.uid) }
                    }
                }
            SpotifyGraphqlClient.graphqlPost(
                operationName = "removeFromPlaylist",
                variables = vars,
            )
            SpotifyGraphqlClient.log("D", "removeTracksFromPlaylist: removed ${items.size} items from $playlistId")
        }

    suspend fun moveItemsInPlaylist(
        playlistId: String,
        uids: List<String>,
        beforeUid: String?,
    ): Result<Unit> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("playlistUri", "spotify:playlist:$playlistId")
                    putJsonArray("uids") {
                        uids.forEach { add(it) }
                    }
                    putJsonObject("newPosition") {
                        if (beforeUid != null) {
                            put("moveType", "BEFORE_UID")
                            put("fromUid", beforeUid)
                        } else {
                            put("moveType", "BOTTOM_OF_PLAYLIST")
                            put("fromUid", JsonNull)
                        }
                    }
                }
            SpotifyGraphqlClient.graphqlPost(
                operationName = "moveItemsInPlaylist",
                variables = vars,
            )
            SpotifyGraphqlClient.log("D", "moveItemsInPlaylist: moved ${uids.size} items (before=$beforeUid) in $playlistId")
        }

    suspend fun editPlaylistAttributes(
        playlistId: String,
        newName: String? = null,
        newDescription: String? = null,
    ): Result<Unit> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("playlistUri", "spotify:playlist:$playlistId")
                    if (newName != null) put("newName", newName)
                    if (newDescription != null) put("newDescription", newDescription)
                }
            SpotifyGraphqlClient.graphqlPost(
                operationName = "editPlaylistAttributes",
                variables = vars,
            )
            SpotifyGraphqlClient.log("D", "editPlaylistAttributes: updated $playlistId (name=$newName)")
        }
}
