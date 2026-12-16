// Based on Mochy-Music (GPL-3.0) | Modified by MuwMix for Yuma (2026)

package moe.rukamori.archivetune.ui.screens.recap

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.util.AtomicFile
import timber.log.Timber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.App
import moe.rukamori.archivetune.innertube.network.SharedHttpClient
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Immutable
data class GenreShare(
    val name: String,
    val fraction: Float,
    val playTimeMs: Long,
    val thumbnailUrl: String? = null,
)

internal object RecapGenres {
    private const val Tag = "RecapGenres"
    private const val MaxLookupsPerCall = 12
    private const val CacheVersion = 1
    private const val CacheFileName = "recap_genres_cache.json"
    internal const val CACHE_TTL_MS: Long = 30L * 24L * 60L * 60L * 1000L

    @Serializable
    internal data class CachedGenreEntry(
        val genre: String,
        val updatedAtEpochMs: Long,
    )

    @Serializable
    private data class DiskCachePayload(
        val v: Int = CacheVersion,
        val entries: Map<String, CachedGenreEntry> = emptyMap(),
    )

    private val cacheJson =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    internal val client: OkHttpClient by lazy {
        SharedHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val mutex = Mutex()
    private val artistGenres = ConcurrentHashMap<String, CachedGenreEntry>()
    @Volatile private var loadedCachePath: String? = null

    fun keyOf(name: String): String = name.trim().lowercase(Locale.ROOT)

    private fun defaultCacheFile(context: Context?): File? {
        val dir =
            context?.applicationContext?.filesDir
                ?: context?.filesDir
                ?: runCatching { App.instance.filesDir }.getOrNull()
        return dir?.let { File(it, CacheFileName) }
    }

    /**
     * Resolves primary genres for [artists] via the iTunes Search API (artist lookup with
     * top-track fallback), caches results in memory and atomically on disk (30-day TTL),
     * and aggregates listening time locally without touching Room.
     */
    suspend fun shares(
        artists: List<RecapArtist>,
        context: Context? = null,
    ): List<GenreShare> =
        sharesInternal(
            artists = artists,
            cacheFile = defaultCacheFile(context),
            nowMs = System.currentTimeMillis(),
            remoteFetcher = { artistName, topTrackTitle -> itunesGenre(artistName, topTrackTitle) },
        )

    internal suspend fun sharesInternal(
        artists: List<RecapArtist>,
        cacheFile: File?,
        nowMs: Long = System.currentTimeMillis(),
        interLookupDelayMs: Long = 220L,
        remoteFetcher: suspend (artistName: String, topTrackTitle: String?) -> String?,
    ): List<GenreShare> = withContext(Dispatchers.IO) {
        if (artists.isEmpty()) return@withContext emptyList()
        val known =
            lookUp(
                artists = artists,
                cacheFile = cacheFile,
                nowMs = nowMs,
                interLookupDelayMs = interLookupDelayMs,
                remoteFetcher = remoteFetcher,
            )
        val totals = LinkedHashMap<String, Long>()
        val covers = HashMap<String, String>()
        for (artist in artists) {
            val genre = known[keyOf(artist.name)] ?: continue
            totals[genre] = (totals[genre] ?: 0L) + artist.playTimeMs
            if (genre !in covers) {
                val cover = artist.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: artist.topSong?.thumbnailUrl?.takeIf { it.isNotBlank() }
                if (cover != null) covers[genre] = cover
            }
        }
        val sum = totals.values.sum().takeIf { it > 0L } ?: run {
            Timber.tag(Tag).d("Resolved %d/%d artists, 0 genres aggregated", known.size, artists.size)
            return@withContext emptyList()
        }
        val result = totals.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .take(10)
            .map { GenreShare(it.key, it.value.toFloat() / sum, it.value, covers[it.key]) }
        Timber.tag(Tag).d("Resolved %d/%d artists into %d genres", known.size, artists.size, result.size)
        result
    }

    private suspend fun lookUp(
        artists: List<RecapArtist>,
        cacheFile: File?,
        nowMs: Long,
        interLookupDelayMs: Long,
        remoteFetcher: suspend (artistName: String, topTrackTitle: String?) -> String?,
    ): Map<String, String> = mutex.withLock {
        var dirty = ensureDiskCacheLoadedLocked(cacheFile, nowMs)
        val result = HashMap<String, String>()
        var asked = 0
        var networkUnavailable = false
        for (artist in artists) {
            val key = keyOf(artist.name)
            if (key.isEmpty()) continue
            val cached = artistGenres[key]
            if (cached != null && isFresh(cached, nowMs) && cached.genre.isNotBlank()) {
                result[key] = cached.genre
                continue
            }
            if (cached != null && !isFresh(cached, nowMs)) {
                artistGenres.remove(key)
                dirty = true
            }
            if (networkUnavailable || asked >= MaxLookupsPerCall) continue
            if (asked > 0 && interLookupDelayMs > 0L) delay(interLookupDelayMs)
            asked++
            val fetched =
                try {
                    remoteFetcher(artist.name, artist.topSong?.title)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    Timber.tag(Tag).w(e, "iTunes network unavailable while looking up '%s'", artist.name)
                    networkUnavailable = true
                    null
                } catch (e: Exception) {
                    Timber.tag(Tag).w(e, "iTunes lookup failed for artist='%s'", artist.name)
                    null
                }
            if (!fetched.isNullOrBlank()) {
                artistGenres[key] = CachedGenreEntry(genre = fetched, updatedAtEpochMs = nowMs)
                result[key] = fetched
                dirty = true
            }
        }
        if (dirty && cacheFile != null) {
            persistDiskCacheLocked(cacheFile, nowMs)
        }
        result
    }

    private fun isFresh(entry: CachedGenreEntry, nowMs: Long): Boolean {
        val ageMs = nowMs - entry.updatedAtEpochMs
        return ageMs >= 0L && ageMs <= CACHE_TTL_MS
    }

    private fun ensureDiskCacheLoadedLocked(cacheFile: File?, nowMs: Long): Boolean {
        if (cacheFile == null) return false
        val path = cacheFile.absolutePath
        if (loadedCachePath == path) return false
        loadedCachePath = path
        if (!cacheFile.exists()) return false
        var pruned = false
        try {
            val raw = AtomicFile(cacheFile).readFully().toString(Charsets.UTF_8)
            val payload = cacheJson.decodeFromString<DiskCachePayload>(raw)
            for ((key, entry) in payload.entries) {
                val cleanGenre = entry.genre.trim()
                if (key.isBlank() || cleanGenre.isBlank() || entry.updatedAtEpochMs <= 0L) {
                    pruned = true
                    continue
                }
                val normalized = CachedGenreEntry(genre = cleanGenre, updatedAtEpochMs = entry.updatedAtEpochMs)
                if (isFresh(normalized, nowMs)) {
                    artistGenres.putIfAbsent(key, normalized)
                } else {
                    pruned = true
                }
            }
            Timber.tag(Tag).d("Loaded %d cached genres from disk", artistGenres.size)
        } catch (e: Exception) {
            Timber.tag(Tag).w(e, "Failed to read Recap genre disk cache")
        }
        return pruned
    }

    private fun persistDiskCacheLocked(cacheFile: File, nowMs: Long) {
        try {
            cacheFile.parentFile?.mkdirs()
            val freshEntries = LinkedHashMap<String, CachedGenreEntry>()
            for ((key, entry) in artistGenres) {
                if (key.isBlank() || entry.genre.isBlank() || !isFresh(entry, nowMs)) continue
                freshEntries[key] = entry
            }
            val payload = DiskCachePayload(v = CacheVersion, entries = freshEntries)
            val bytes = cacheJson.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val atomicFile = AtomicFile(cacheFile)
            val stream = atomicFile.startWrite()
            try {
                stream.write(bytes)
                stream.flush()
                atomicFile.finishWrite(stream)
            } catch (writeError: Exception) {
                atomicFile.failWrite(stream)
                throw writeError
            }
        } catch (e: Exception) {
            Timber.tag(Tag).w(e, "Failed to persist Recap genre disk cache")
        }
    }

    internal fun clearMemoryCacheForTest() {
        artistGenres.clear()
        loadedCachePath = null
    }

    private suspend fun itunesGenre(artistName: String, topTrackTitle: String? = null): String? {
        val name = artistName.trim()
        val key = keyOf(name)
        if (key.isEmpty()) return null

        val encodedArtist = URLEncoder.encode(name, Charsets.UTF_8.name())
        val artistUrl = "https://itunes.apple.com/search?term=$encodedArtist&media=music&entity=musicArtist&limit=5"
        fetchItunesPrimaryGenre(artistUrl, name)?.let { return it }

        val track = topTrackTitle?.trim().orEmpty()
        if (track.isEmpty()) return null
        delay(150L)
        val encodedTrack = URLEncoder.encode("$name $track", Charsets.UTF_8.name())
        val songUrl = "https://itunes.apple.com/search?term=$encodedTrack&media=music&entity=song&limit=5"
        return fetchItunesPrimaryGenre(songUrl, name)
    }

    private fun fetchItunesPrimaryGenre(url: String, artistName: String): String? =
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Timber.tag(Tag).w("iTunes HTTP %d for artist='%s'", response.code, artistName)
                    return@use null
                }
                val body = response.body.string()
                val results = JSONObject(body).optJSONArray("results") ?: return@use null
                val entries = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
                val match = entries.firstOrNull {
                    it.optString("artistName").trim().equals(artistName, ignoreCase = true)
                } ?: entries.firstOrNull()
                match?.optString("primaryGenreName")?.takeIf { it.isNotBlank() }
            }
        } catch (e: UnknownHostException) {
            throw e
        } catch (e: ConnectException) {
            throw e
        } catch (e: NoRouteToHostException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(Tag).w(e, "iTunes lookup failed for artist='%s'", artistName)
            null
        }
}
