/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import re.muwmix.yuma.spotify.ArtistTopTracksResponse
import re.muwmix.yuma.spotify.RelatedArtistsResponse
import re.muwmix.yuma.spotify.Spotify.SpotifyException
import re.muwmix.yuma.spotify.SpotifyGraphqlClient
import re.muwmix.yuma.spotify.SpotifyParsers
import re.muwmix.yuma.spotify.arr
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.obj
import re.muwmix.yuma.spotify.runCatchingCancellable
import re.muwmix.yuma.spotify.str

/** O que a página de um artista diz de uma vez só: parecidos e discos mais novos. */
data class SpotifyArtistOverview(
    val artist: SpotifyArtist,
    val relatedArtists: List<SpotifyArtist>,
    val albums: List<SpotifyAlbum>,
)

object SpotifyArtistApi {
    suspend fun artistOverview(artistId: String): Result<SpotifyArtistOverview> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("uri", "spotify:artist:$artistId")
                    put("locale", "")
                }
            val response = SpotifyGraphqlClient.graphqlPost(operationName = "queryArtistOverview", variables = vars)
            parseOverview(artistId, response) ?: throw SpotifyException(500, "Invalid queryArtistOverview response")
        }

    internal fun parseOverview(
        artistId: String,
        response: JsonObject,
    ): SpotifyArtistOverview? {
        val data = response.obj("data")?.obj("artistUnion") ?: return null
        return SpotifyArtistOverview(
            artist = parseArtist(data, "spotify:artist:$artistId") ?: return null,
            relatedArtists =
                data
                    .obj("relatedContent")
                    ?.obj("relatedArtists")
                    ?.arr("items")
                    .orEmpty()
                    .mapNotNull { item -> item.jsonObject.str("uri")?.let { parseArtist(item.jsonObject, it) } },
            albums =
                data
                    .obj("discography")
                    ?.obj("albums")
                    ?.arr("items")
                    .orEmpty()
                    .flatMap { group -> group.jsonObject.obj("releases")?.arr("items").orEmpty() }
                    .map { release ->
                        val album = SpotifyParsers.parseGqlSearchAlbum(release.jsonObject)
                        album.copy(releaseDate = release.jsonObject.obj("date")?.str("isoString") ?: album.releaseDate)
                    }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
                    .distinctBy { it.id },
        )
    }

    private fun parseArtist(
        data: JsonObject,
        uri: String,
    ): SpotifyArtist? {
        val name = data.obj("profile")?.str("name")?.takeIf(String::isNotBlank) ?: return null
        val images = SpotifyParsers.parseGqlImages(data.obj("visuals")?.obj("avatarImage")?.arr("sources"))
        return SpotifyArtist(id = uri.substringAfterLast(":"), name = name, images = images, uri = uri)
    }

    suspend fun artist(artistId: String): Result<SpotifyArtist> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("uri", "spotify:artist:$artistId")
                    put("locale", "")
                }

            val response =
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "queryArtistOverview",
                    variables = vars,
                )

            val artistData =
                response.obj("data")?.obj("artistUnion")
                    ?: throw SpotifyException(500, "Invalid queryArtistOverview response")

            SpotifyArtist(
                id = artistId,
                name = artistData.obj("profile")?.str("name") ?: "",
                images = SpotifyParsers.parseGqlImages(artistData.obj("visuals")?.obj("avatarImage")?.arr("sources")),
                uri = "spotify:artist:$artistId",
            )
        }

    suspend fun artistTopTracks(
        artistId: String,
        market: String = "US",
    ): Result<ArtistTopTracksResponse> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("uri", "spotify:artist:$artistId")
                    put("locale", "")
                }

            val response =
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "queryArtistOverview",
                    variables = vars,
                )

            val artistData =
                response.obj("data")?.obj("artistUnion")
                    ?: throw SpotifyException(500, "Invalid queryArtistOverview response")

            val topTracksItems =
                artistData
                    .obj("discography")
                    ?.obj("topTracks")
                    ?.arr("items") ?: JsonArray(emptyList())

            val tracks =
                topTracksItems.mapNotNull { elem ->
                    val trackObj = elem.jsonObject.obj("track") ?: return@mapNotNull null
                    SpotifyParsers.parseGqlTrack(trackObj)
                }

            ArtistTopTracksResponse(tracks = tracks)
        }

    suspend fun artistRelatedArtists(artistId: String): Result<List<SpotifyArtist>> =
        runCatchingCancellable {
            val vars =
                buildJsonObject {
                    put("uri", "spotify:artist:$artistId")
                    put("locale", "")
                }

            val response =
                SpotifyGraphqlClient.graphqlPost(
                    operationName = "queryArtistOverview",
                    variables = vars,
                )

            val artistData =
                response.obj("data")?.obj("artistUnion")
                    ?: throw SpotifyException(500, "Invalid queryArtistOverview response")

            val relatedItems =
                artistData
                    .obj("relatedContent")
                    ?.obj("relatedArtists")
                    ?.arr("items")
                    ?: JsonArray(emptyList())

            relatedItems.mapNotNull { elem ->
                val uri = elem.jsonObject.str("uri") ?: return@mapNotNull null
                val id = uri.substringAfterLast(":")
                val name = elem.jsonObject.obj("profile")?.str("name") ?: return@mapNotNull null
                val images =
                    SpotifyParsers.parseGqlImages(
                        elem.jsonObject
                            .obj("visuals")
                            ?.obj("avatarImage")
                            ?.arr("sources"),
                    )
                SpotifyArtist(id = id, name = name, images = images, uri = uri)
            }
        }

    suspend fun relatedArtists(artistId: String): Result<RelatedArtistsResponse> =
        runCatchingCancellable {
            SpotifyGraphqlClient.authenticatedGet("artists/$artistId/related-artists")
        }
}
