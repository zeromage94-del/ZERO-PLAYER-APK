/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.unison

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import re.muwmix.yuma.unison.models.UnisonEntry
import re.muwmix.yuma.unison.models.UnisonResponse
import re.muwmix.yuma.unison.models.UnisonSearchResponse

object Unison {
    private const val API_BASE_URL = "https://unison.boidu.dev/"
    private const val MAX_SEARCH_RESULTS = 5

    private val jsonFormat by lazy {
        Json {
            isLenient = true
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }

    private val client by lazy {
        HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(jsonFormat)
            }

            install(HttpTimeout) {
                requestTimeoutMillis = 7000
                connectTimeoutMillis = 6000
                socketTimeoutMillis = 7000
            }

            defaultRequest {
                url(API_BASE_URL)
            }

            expectSuccess = false
        }
    }

    var logger: ((String) -> Unit)? = null

    private val youtubeIdRegex = Regex("^[A-Za-z0-9_-]{11}$")
    private val consecutiveNetworkErrors = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    private var networkCooldownUntilMs = 0L

    private const val NETWORK_ERROR_THRESHOLD = 2
    private const val NETWORK_COOLDOWN_MS = 5 * 60_000L

    /** Faixas do Spotify (`spotify:...`) ou locais não existem no índice por vídeo: exige videoId de 11 caracteres. */
    internal fun isYouTubeId(id: String): Boolean = youtubeIdRegex.matches(id)

    private fun isCoolingDown(): Boolean = System.currentTimeMillis() < networkCooldownUntilMs

    private fun recordNetworkSuccess() {
        consecutiveNetworkErrors.set(0)
        networkCooldownUntilMs = 0L
    }

    private fun recordNetworkFailure() {
        if (consecutiveNetworkErrors.incrementAndGet() >= NETWORK_ERROR_THRESHOLD) {
            networkCooldownUntilMs = System.currentTimeMillis() + NETWORK_COOLDOWN_MS
            consecutiveNetworkErrors.set(0)
            logger?.invoke("Unison entered 5m cooldown after consecutive network/timeout errors")
        }
    }

    private suspend fun fetchEntry(
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int,
    ): UnisonEntry? {
        if (isCoolingDown()) return null
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()

        if (cleanTitle.isBlank() || cleanArtist.isBlank()) return null

        if (videoId != null && isYouTubeId(videoId)) {
            logger?.invoke("Fetching Unison lyrics by videoId: $videoId")
            val byId = fetchByVideoId(videoId)
            if (byId != null) return byId
            if (isCoolingDown()) return null
            logger?.invoke("No match by videoId, falling back to metadata search")
        }

        return fetchByMetadata(cleanTitle, cleanArtist, album?.trim(), durationSeconds)
    }

    private suspend fun fetchByVideoId(videoId: String): UnisonEntry? {
        return try {
            val response =
                client.get("lyrics") {
                    parameter("v", videoId)
                }
            recordNetworkSuccess()
            logger?.invoke("Unison videoId response status: ${response.status}")
            if (!response.status.isSuccess()) return null
            val body = response.bodyAsText()
            val parsed = runCatching { jsonFormat.decodeFromString<UnisonResponse>(body) }.getOrNull()
            parsed?.takeIf { it.success }?.data?.takeIf { it.lyrics.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordNetworkFailure()
            logger?.invoke("Unison videoId fetch error: ${e.message}")
            null
        }
    }

    private suspend fun fetchById(id: Long): UnisonEntry? {
        return try {
            val response = client.get("lyrics/$id")
            logger?.invoke("Unison ID response status: ${response.status}")
            if (!response.status.isSuccess()) return null
            val body = response.bodyAsText()
            val parsed = runCatching { jsonFormat.decodeFromString<UnisonResponse>(body) }.getOrNull()
            parsed?.takeIf { it.success }?.data?.takeIf { it.lyrics.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger?.invoke("Unison ID fetch error: ${e.message}")
            null
        }
    }

    private suspend fun fetchByMetadata(
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int,
    ): UnisonEntry? {
        if (isCoolingDown()) return null
        logger?.invoke("Fetching Unison lyrics by metadata: title=$title, artist=$artist, album=$album, duration=$durationSeconds")
        return try {
            val response =
                client.get("lyrics") {
                    parameter("song", title)
                    parameter("artist", artist)
                    if (!album.isNullOrBlank()) parameter("album", album)
                    if (durationSeconds > 0) parameter("duration", durationSeconds)
                }
            recordNetworkSuccess()
            logger?.invoke("Unison metadata response status: ${response.status}")
            if (!response.status.isSuccess()) return null
            val body = response.bodyAsText()
            val parsed = runCatching { jsonFormat.decodeFromString<UnisonResponse>(body) }.getOrNull()
            parsed?.takeIf { it.success }?.data?.takeIf { it.lyrics.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordNetworkFailure()
            logger?.invoke("Unison metadata fetch error: ${e.message}")
            null
        }
    }

    private suspend fun searchEntries(
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int,
    ): List<UnisonEntry> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() || cleanArtist.isBlank()) return emptyList()

        logger?.invoke("Searching Unison lyrics: title=$cleanTitle, artist=$cleanArtist")
        return try {
            val response =
                client.get("lyrics/search") {
                    parameter("song", cleanTitle)
                    parameter("artist", cleanArtist)
                    if (!album.isNullOrBlank()) parameter("album", album.trim())
                    if (durationSeconds > 0) parameter("duration", durationSeconds)
                }
            logger?.invoke("Unison search response status: ${response.status}")
            if (!response.status.isSuccess()) return emptyList()
            val body = response.bodyAsText()
            val parsed = runCatching { jsonFormat.decodeFromString<UnisonSearchResponse>(body) }.getOrNull()
            val summaries = parsed?.takeIf { it.success }?.data.orEmpty()
            val entries = mutableListOf<UnisonEntry>()
            for (summary in summaries) {
                currentCoroutineContext().ensureActive()
                if (entries.size >= MAX_SEARCH_RESULTS) break
                val entry = summary.toEntry() ?: fetchById(summary.id)
                if (entry != null) entries += entry
            }
            entries
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger?.invoke("Unison search fetch error: ${e.message}")
            emptyList()
        }
    }

    suspend fun getLyrics(
        videoId: String? = null,
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
    ): Result<String> =
        try {
            require(title.isNotBlank() && artist.isNotBlank()) { "Song title and artist are required" }
            val entry =
                fetchEntry(videoId, title, artist, album, durationSeconds)
                    ?: throw IllegalStateException("Lyrics unavailable")
            logger?.invoke("Unison got lyrics: format=${entry.format}, syncType=${entry.syncType}, length=${entry.lyrics.length}")
            Result.success(entry.lyrics)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    suspend fun getAllLyrics(
        videoId: String? = null,
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
        callback: (String) -> Unit,
    ) {
        val results = searchEntries(title, artist, album, durationSeconds)
        var count = 0
        for (entry in results) {
            currentCoroutineContext().ensureActive()
            if (count >= MAX_SEARCH_RESULTS) break
            logger?.invoke("Unison search result ${count + 1}: format=${entry.format}, syncType=${entry.syncType}")
            callback(entry.lyrics)
            count++
        }
        if (count == 0) {
            currentCoroutineContext().ensureActive()
            val single = fetchEntry(videoId, title, artist, album, durationSeconds)
            if (single != null) {
                logger?.invoke("Unison getAllLyrics fallback to single fetch: format=${single.format}")
                callback(single.lyrics)
            }
        }
    }
}
