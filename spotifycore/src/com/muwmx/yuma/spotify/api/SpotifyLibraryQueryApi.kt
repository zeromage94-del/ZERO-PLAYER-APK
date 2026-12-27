/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.api

import io.ktor.client.request.parameter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import re.muwmix.yuma.spotify.SpotifyException
import re.muwmix.yuma.spotify.SpotifyGraphqlClient
import re.muwmix.yuma.spotify.SpotifyParsers
import re.muwmix.yuma.spotify.arr
import re.muwmix.yuma.spotify.asObjOrNull
import re.muwmix.yuma.spotify.int
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyRecentlyPlayed
import re.muwmix.yuma.spotify.models.SpotifySavedTrack
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.models.SpotifyUser
import re.muwmix.yuma.spotify.obj
import re.muwmix.yuma.spotify.runCatchingCancellable
import re.muwmix.yuma.spotify.str

object SpotifyLibraryQueryApi {
    suspend fun me(): Result<SpotifyUser> =
        runCatchingCancellable {
            try {
                val response = SpotifyGraphqlClient.graphqlPost(operationName = "profileAttributes")
                val profile =
                    response.obj("data")?.obj("me")?.obj("profile")
                        ?: throw SpotifyException(500, "Invalid profileAttributes response")
                val uri = profile.str("uri") ?: ""
                SpotifyUser(
                    id = uri.substringAfterLast(":"),
                    displayName = profile.str("name"),
                    email = null,
                    images = SpotifyParsers.parseGqlImages(profile.obj("avatar")?.arr("sources")),
                )
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                SpotifyGraphqlClient.log("W", "GQL me() failed, falling back to REST: ${e.message}")
                SpotifyGraphqlClient.authenticatedGet<SpotifyUser>("me")
            }
        }

    suspend fun myArtists(
        limit: Int = 50,
        offset: Int = 0,
    ): Result<SpotifyPaging<SpotifyArtist>> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    putJsonArray("filters") { add("Artists") }
                    put("order", null as String?)
                    put("textFilter", "")
                    putJsonArray("features") {
                        add("LIKED_SONGS")
                        add("YOUR_EPISODES_V2")
                        add("PRERELEASES")
                        add("EVENTS")
                    }
                    put("limit", limit)
                    put("offset", offset)
                    put("flatten", false)
                    putJsonArray("expandedFolders") {}
                    put("folderUri", null as String?)
                    put("includeFoldersWhenFlattening", true)
                }

            val response =
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "libraryV3",
                    variables = vars,
                )

            val libraryData =
                response.obj("data")?.obj("me")?.obj("libraryV3")
                    ?: throw SpotifyException(500, "Invalid libraryV3 response")

            val totalCount = libraryData.int("totalCount") ?: 0
            val pagingInfo = libraryData.obj("pagingInfo")

            val artists =
                libraryData.arr("items")?.mapNotNull { itemElem ->
                    val wrapper = itemElem.asObjOrNull()?.obj("item") ?: return@mapNotNull null
                    val typeName = wrapper.str("__typename") ?: ""
                    if (!typeName.contains("Artist", ignoreCase = true)) return@mapNotNull null
                    val data = wrapper.obj("data") ?: return@mapNotNull null

                    val artistUri = wrapper.str("_uri") ?: data.str("uri") ?: return@mapNotNull null
                    val artistId = artistUri.substringAfterLast(":")
                    val name =
                        data.obj("profile")?.str("name")
                            ?: data.str("name")
                            ?: return@mapNotNull null

                    val images =
                        data
                            .obj("visuals")
                            ?.obj("avatarImage")
                            ?.arr("sources")
                            ?.let { SpotifyParsers.parseGqlImages(it) }
                            ?: emptyList()

                    SpotifyArtist(
                        id = artistId,
                        name = name,
                        images = images,
                        uri = artistUri,
                    )
                } ?: emptyList()

            SpotifyPaging(
                items = artists,
                total = totalCount,
                limit = pagingInfo?.int("limit") ?: limit,
                offset = pagingInfo?.int("offset") ?: offset,
            )
        }

    suspend fun likedSongs(
        limit: Int = 50,
        offset: Int = 0,
    ): Result<SpotifyPaging<SpotifySavedTrack>> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("offset", offset)
                    put("limit", limit)
                }

            val response =
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "fetchLibraryTracks",
                    variables = vars,
                )

            parseLikedSongs(response, limit, offset).also { page ->
                SpotifyGraphqlClient.log("D", "likedSongs GQL: received ${page.items.size} tracks, total: ${page.total}")
            }
        }

    internal fun parseLikedSongs(
        response: JsonObject,
        limit: Int,
        offset: Int,
    ): SpotifyPaging<SpotifySavedTrack> {
        val tracksData =
            response
                .obj("data")
                ?.obj("me")
                ?.obj("library")
                ?.obj("tracks")
                ?: throw SpotifyException(500, "Invalid fetchLibraryTracks response")

        val rawItems = tracksData.arr("items")
        val totalCount = tracksData.int("totalCount")
        // Sem itens e sem total não é lista vazia: é resposta com erro, e a sincronização descurtiria tudo.
        if (rawItems == null && totalCount == null) throw SpotifyException(500, "Invalid fetchLibraryTracks response")
        val pagingInfo = tracksData.obj("pagingInfo")

        val savedTracks =
            rawItems?.mapNotNull { elem ->
                val trackWrapper = elem.asObjOrNull()?.obj("track") ?: return@mapNotNull null
                val trackData = trackWrapper.obj("data") ?: return@mapNotNull null
                val wrapperUri = trackWrapper.str("_uri") ?: trackWrapper.str("uri")
                val track = SpotifyParsers.parseGqlTrack(trackData, uriOverride = wrapperUri)
                if (track.id.isBlank() || track.name.isBlank()) return@mapNotNull null
                SpotifySavedTrack(track = track)
            } ?: emptyList()

        return SpotifyPaging(
            items = savedTracks,
            total = totalCount ?: 0,
            limit = pagingInfo?.int("limit") ?: limit,
            offset = pagingInfo?.int("offset") ?: offset,
            rawItemCount = rawItems?.size ?: 0,
        )
    }

    suspend fun addToLibrary(uris: List<String>): Result<Unit> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    putJsonArray("libraryItemUris") {
                        uris.forEach { add(it) }
                    }
                }
            SpotifyGraphqlClient.graphqlPost(
                operationName = "addToLibrary",
                variables = vars,
            )
            SpotifyGraphqlClient.log("D", "addToLibrary: added ${uris.size} items")
        }

    suspend fun removeFromLibrary(uris: List<String>): Result<Unit> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    putJsonArray("libraryItemUris") {
                        uris.forEach { add(it) }
                    }
                }
            SpotifyGraphqlClient.graphqlPost(
                operationName = "removeFromLibrary",
                variables = vars,
            )
            SpotifyGraphqlClient.log("D", "removeFromLibrary: removed ${uris.size} items")
        }

    // Início e Biblioteca pedem os recentes juntos: depois de um 429, espera o Retry-After em vez de insistir.
    @Volatile
    private var recentlyPlayedBlockedUntilMs = 0L

    suspend fun recentlyPlayed(limit: Int = 20): Result<SpotifyRecentlyPlayed> {
        val now = System.currentTimeMillis()
        if (now < recentlyPlayedBlockedUntilMs) {
            val waitSec = (recentlyPlayedBlockedUntilMs - now + 999) / 1000
            return Result.failure(SpotifyException(429, "Rate limited", retryAfterSec = waitSec))
        }
        return runCatchingCancellable {
            SpotifyGraphqlClient.authenticatedGet<SpotifyRecentlyPlayed>("me/player/recently-played", failFastOn429 = true) {
                parameter("limit", limit)
            }
        }.onFailure { error ->
            val spotifyError = error as? SpotifyException
            if (spotifyError?.statusCode == 429) {
                // A Web API REST recusa sistematicamente tokens do Web Player com 429 (Retry-After: 3s).
                // Evita bater novamente a cada abertura da Home aplicando cooldown mínimo de 10 minutos.
                val waitSec = maxOf(spotifyError.retryAfterSec.takeIf { it > 0 } ?: 30L, 600L)
                recentlyPlayedBlockedUntilMs = System.currentTimeMillis() + waitSec * 1000L
            }
        }
    }

    suspend fun topTracks(
        timeRange: String = "medium_term",
        limit: Int = 50,
        offset: Int = 0,
    ): Result<SpotifyPaging<SpotifyTrack>> =
        runCatchingCancellable {
            parseTopTracks(topContent(timeRange, limit, offset, artists = false), limit, offset)
        }

    suspend fun topArtists(
        timeRange: String = "medium_term",
        limit: Int = 50,
        offset: Int = 0,
    ): Result<SpotifyPaging<SpotifyArtist>> =
        runCatchingCancellable {
            parseTopArtists(topContent(timeRange, limit, offset, artists = true), limit, offset)
        }

    /** Faixas ou artistas mais ouvidos pela mesma consulta do player web; a Web API recusa o token dele com 429. */
    private suspend fun topContent(
        timeRange: String,
        limit: Int,
        offset: Int,
        artists: Boolean,
    ): JsonObject {
        val input =
            buildJsonObject {
                put("offset", offset)
                put("limit", limit)
                put("sortBy", "AFFINITY")
                put(
                    "timeRange",
                    when (timeRange) {
                        "short_term" -> "SHORT_TERM"
                        "long_term" -> "LONG_TERM"
                        else -> "MID_TERM"
                    },
                )
            }
        return SpotifyGraphqlClient.graphqlPost(
            operationName = "userTopContent",
            variables =
                buildJsonObject {
                    put("includeTopArtists", artists)
                    put("topArtistsInput", input)
                    put("includeTopTracks", !artists)
                    put("topTracksInput", input)
                },
        )
    }

    internal fun parseTopTracks(
        response: JsonObject,
        limit: Int,
        offset: Int,
    ): SpotifyPaging<SpotifyTrack> {
        val page = topContentPage(response, "topTracks")
        val tracks =
            page.arr("items")?.mapNotNull { elem ->
                val data = elem.asObjOrNull()?.obj("data")?.takeIf { it.str("__typename") == "Track" } ?: return@mapNotNull null
                SpotifyParsers.parseGqlTrack(data).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
            } ?: emptyList()
        return SpotifyPaging(items = tracks, total = page.int("totalCount") ?: tracks.size, limit = limit, offset = offset)
    }

    internal fun parseTopArtists(
        response: JsonObject,
        limit: Int,
        offset: Int,
    ): SpotifyPaging<SpotifyArtist> {
        val page = topContentPage(response, "topArtists")
        val artists =
            page.arr("items")?.mapNotNull { elem ->
                val data = elem.asObjOrNull()?.obj("data")?.takeIf { it.str("__typename") == "Artist" } ?: return@mapNotNull null
                SpotifyParsers.parseGqlSearchArtist(data).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
            } ?: emptyList()
        return SpotifyPaging(items = artists, total = page.int("totalCount") ?: artists.size, limit = limit, offset = offset)
    }

    private fun topContentPage(
        response: JsonObject,
        key: String,
    ): JsonObject =
        response.obj("data")?.obj("me")?.obj("profile")?.obj(key)
            ?: throw SpotifyException(500, "Invalid userTopContent response")

    suspend fun track(trackId: String): Result<SpotifyTrack> =
        runCatchingCancellable {
            parseTrackUnion(
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "getTrack",
                    variables = buildJsonObject { put("uri", "spotify:track:$trackId") },
                ),
            )
        }

    internal fun parseTrackUnion(response: JsonObject): SpotifyTrack {
        val data =
            response.obj("data")?.obj("trackUnion")?.takeIf { it.str("__typename") == "Track" }
                ?: throw SpotifyException(404, "Spotify track not found")
        // Aqui os artistas vêm em duas listas; o parser comum espera uma só.
        val artists =
            buildJsonObject {
                putJsonArray("items") {
                    listOf("firstArtist", "otherArtists").forEach { key ->
                        data.obj(key)?.arr("items")?.forEach { add(it) }
                    }
                }
            }
        return SpotifyParsers.parseGqlTrack(JsonObject(data + ("artists" to artists)))
    }
}
