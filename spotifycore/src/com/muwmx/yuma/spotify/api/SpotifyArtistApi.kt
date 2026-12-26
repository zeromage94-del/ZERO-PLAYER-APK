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
import re.muwmix.yuma.spotify.asObjOrNull
import re.muwmix.yuma.spotify.int
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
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
        val artist = parseArtist(data, "spotify:artist:$artistId") ?: return null
        return SpotifyArtistOverview(
            artist = artist,
            relatedArtists =
                data
                    .obj("relatedContent")
                    ?.obj("relatedArtists")
                    ?.arr("items")
                    .orEmpty()
                    .mapNotNull { item ->
                        val obj = item.asObjOrNull() ?: return@mapNotNull null
                        obj.str("uri")?.let { parseArtist(obj, it) }
                    },
            albums =
                releases(data.obj("discography"))
                    .map { release ->
                        val album = SpotifyParsers.parseGqlSearchAlbum(release)
                        album.copy(
                            // Na página do artista os discos vêm sem o nome dele.
                            artists = album.artists.ifEmpty { listOf(SpotifySimpleArtist(id = artist.id, name = artist.name)) },
                            releaseDate = release.obj("date")?.let(::day) ?: album.releaseDate,
                        )
                    }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
                    .distinctBy { it.id },
        )
    }

    /** O último lançamento, os álbuns e os singles. */
    private fun releases(discography: JsonObject?): List<JsonObject> =
        listOfNotNull(discography?.obj("latest")) +
            listOf("albums", "singles").flatMap { kind ->
                discography
                    ?.obj(kind)
                    ?.arr("items")
                    .orEmpty()
                    .flatMap { group -> group.asObjOrNull()?.obj("releases")?.arr("items").orEmpty() }
                    .mapNotNull { it.asObjOrNull() }
            }

    /** Na página do artista a data vem em partes (ano, mês e dia), e não em `isoString` como na do álbum. */
    private fun day(date: JsonObject): String? {
        date.str("isoString")?.let { return it }
        val year = date.int("year") ?: return null
        val month = date.int("month") ?: return null
        val day = date.int("day") ?: return null
        return "%04d-%02d-%02d".format(java.util.Locale.ROOT, year, month, day)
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
                    val trackObj = elem.asObjOrNull()?.obj("track") ?: return@mapNotNull null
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
                val obj = elem.asObjOrNull() ?: return@mapNotNull null
                val uri = obj.str("uri") ?: return@mapNotNull null
                val id = uri.substringAfterLast(":")
                val name = obj.obj("profile")?.str("name") ?: return@mapNotNull null
                val images =
                    SpotifyParsers.parseGqlImages(
                        obj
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
