/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.spotify.mapping.SpotifyEntityMapper
import re.muwmix.yuma.spotify.matching.SpotifySearchScorer
import re.muwmix.yuma.spotify.matching.TrackMatcher
import re.muwmix.yuma.spotify.models.SpotifySimpleAlbum
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.parser.SpotifyLocalFile
import re.muwmix.yuma.utils.LikeSourceResolver
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

const val SPOTIFY_PLACEHOLDER_PREFIX = "spotify:"

const val SPOTIFY_LOCAL_FILE_PLACEHOLDER_PREFIX = SPOTIFY_PLACEHOLDER_PREFIX + SpotifyLocalFile.ID_PREFIX

fun SpotifyTrack.toPlaceholderId(): String? =
    LikeSourceResolver.extractCleanSpotifyId(id)?.let { SPOTIFY_PLACEHOLDER_PREFIX + it }

fun SpotifyTrack.toPlaceholderMetadata(): MediaMetadata? {
    val placeholderId = toPlaceholderId() ?: return null
    return MediaMetadata(
        id = placeholderId,
        title = name,
        artists =
            artists.map { artist ->
                MediaMetadata.Artist(id = artist.id ?: "spotify:artist:${artist.name}", name = artist.name)
            },
        duration = if (durationMs > 0) durationMs / 1000 else -1,
        thumbnailUrl = SpotifyEntityMapper.getTrackThumbnail(this),
        album =
            album?.takeIf { it.name.isNotBlank() }?.let {
                MediaMetadata.Album(id = it.id.ifBlank { "spotify:album:$placeholderId" }, title = it.name)
            },
        explicit = explicit,
        isrc = externalIds?.isrc?.takeIf { it.isNotBlank() },
    )
}

fun MediaMetadata.toPlaceholderSpotifyTrack(): SpotifyTrack =
    SpotifyTrack(
        id = id,
        name = title,
        artists = artists.map { artist -> SpotifySimpleArtist(id = artist.id, name = artist.name) },
        album = album?.let { SpotifySimpleAlbum(id = it.id, name = it.title) },
        durationMs = if (duration > 0) duration * 1000 else 0,
        explicit = explicit,
    )

/**
 * Keeps the entries used most recently, up to [minCapacity]. A single batch larger than half of that raises the
 * limit to twice its size: a track of a long queue without its metadata could no longer be matched, nor played.
 */
internal class RecentEntries<V : Any>(
    minCapacity: Int,
) {
    private var capacity = minCapacity
    private val entries = LinkedHashMap<String, V>(16, 0.75f, true)

    @Synchronized
    operator fun get(key: String): V? = entries[key]

    @Synchronized
    operator fun set(key: String, value: V) {
        entries[key] = value
        trim()
    }

    @Synchronized
    fun putAll(batch: Map<String, V>) {
        capacity = maxOf(capacity, batch.size * 2)
        entries.putAll(batch)
        trim()
    }

    private fun trim() {
        val oldest = entries.keys.iterator()
        while (entries.size > capacity && oldest.hasNext()) {
            oldest.next()
            oldest.remove()
        }
    }
}

object SpotifyPlaceholders {
    private const val RESOLVE_TIMEOUT_MS = 15_000L
    private const val UNMATCHED_TTL_MS = 10 * 60 * 1000L

    private val resolveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val MAX_REMEMBERED = 2_000
    private val metadataById = RecentEntries<MediaMetadata>(MAX_REMEMBERED)
    private val resolvedIds = RecentEntries<String>(MAX_REMEMBERED)

    private val inFlight =
        MatchPriority.entries.associateWith { ConcurrentHashMap<String, CompletableDeferred<MediaMetadata?>>() }
    private val unmatchedAt = ConcurrentHashMap<String, Long>()

    @Volatile
    var isOnline: () -> Boolean = { true }

    fun isPlaceholder(id: String?): Boolean =
        id != null &&
            id.startsWith(SPOTIFY_PLACEHOLDER_PREFIX) &&
            id.length > SPOTIFY_PLACEHOLDER_PREFIX.length &&
            !id.startsWith("spotify:track:")

    fun register(items: Iterable<MediaMetadata>) {
        metadataById.putAll(items.filter { isPlaceholder(it.id) }.associateBy { it.id })
    }

    /** Nomes do Spotify desta faixa enquanto a fila ou a playlist estiver em memória. */
    fun metadataFor(id: String): MediaMetadata? = metadataById[id]

    /**
     * ID usado nos caches e nas URLs de [mediaId]: o par do YouTube já encontrado para um `spotify:<id>`,
     * ou o próprio ID. Não procura nada; serve para limpar o que de fato tocou.
     */
    fun streamIdFor(mediaId: String): String = resolvedIds[mediaId] ?: mediaId

    fun markUnmatched(id: String) {
        if (isPlaceholder(id) && isOnline()) unmatchedAt[id] = System.currentTimeMillis()
    }

    fun clearUnmatched(id: String) {
        unmatchedAt.remove(id)
    }

    fun isKnownUnmatched(id: String?): Boolean {
        if (id == null) return false
        val at = unmatchedAt[id] ?: return false
        if (System.currentTimeMillis() - at < UNMATCHED_TTL_MS) return true
        unmatchedAt.remove(id, at)
        return false
    }

    suspend fun resolve(
        placeholderId: String,
        database: MusicDatabase,
        priority: MatchPriority = MatchPriority.PLAYING,
        force: Boolean = false,
    ): MediaMetadata? {
        if (!isPlaceholder(placeholderId)) return null
        if (force) {
            unmatchedAt.remove(placeholderId)
        } else if (isKnownUnmatched(placeholderId)) {
            val hasStoredMatch = withContext(Dispatchers.IO) {
                val cleanId = LikeSourceResolver.extractCleanSpotifyId(placeholderId) ?: placeholderId
                database.getSpotifyMatch(cleanId) != null
            }
            if (!hasStoredMatch) return null
            unmatchedAt.remove(placeholderId)
        }
        val owners = inFlight.getValue(priority)
        while (true) {
            val running =
                MatchPriority.entries
                    .filter { it.ordinal <= priority.ordinal }
                    .firstNotNullOfOrNull { inFlight.getValue(it)[placeholderId] }
            if (running != null) {
                try {
                    return running.await()
                } catch (_: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            val owner = CompletableDeferred<MediaMetadata?>()
            if (owners.putIfAbsent(placeholderId, owner) != null) continue
            resolveScope.launch {
                try {
                    owner.complete(resolveUncached(placeholderId, database, priority))
                } catch (e: Throwable) {
                    owner.completeExceptionally(e)
                } finally {
                    owners.remove(placeholderId, owner)
                }
            }
            try {
                return owner.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                continue
            }
        }
    }
    suspend fun youtubeIdFor(mediaId: String): String {
        if (!isPlaceholder(mediaId)) return mediaId
        val database = SpotifyPlaybackResolver.database() ?: return mediaId
        return try {
            resolve(mediaId, database, MatchPriority.UPCOMING)?.id ?: mediaId
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            mediaId
        }
    }
    fun resolveBlocking(
        placeholderId: String,
        database: MusicDatabase,
        force: Boolean = false,
    ): MediaMetadata? =
        try {
            runBlocking { withTimeout(RESOLVE_TIMEOUT_MS.milliseconds) { resolve(placeholderId, database, force = force) } }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Matching $placeholderId took longer than ${RESOLVE_TIMEOUT_MS / 1000} s", e)
        }

    private fun findOnDevice(
        source: MediaMetadata,
        database: MusicDatabase,
    ): MediaMetadata? {
        val artists = source.artists.map { it.name }.filter { it.isNotBlank() }
        return database
            .localSongsByTitle(source.title)
            .firstOrNull { song ->
                artists.isEmpty() || localFileScorer.hasArtistEvidence(artists, song.song.title, song.artists.map { it.name })
            }?.toMediaMetadata()
    }

    private val localFileScorer = SpotifySearchScorer(TrackMatcher())

    private suspend fun resolveUncached(
        placeholderId: String,
        database: MusicDatabase,
        priority: MatchPriority,
    ): MediaMetadata? {
        val source =
            metadataById[placeholderId]
                ?: database.getSongByIdBlocking(placeholderId)?.toMediaMetadata()
                ?: run {
                    Timber.tag("SpotifyMatching").w("No metadata for placeholder %s", placeholderId)
                    return null
                }
        if (placeholderId.startsWith(SPOTIFY_LOCAL_FILE_PLACEHOLDER_PREFIX)) {
            findOnDevice(source, database)?.let { return it }
        }
        val resolved =
            SpotifyPlaybackResolver.resolveToMetadata(
                track = source.toPlaceholderSpotifyTrack(),
                database = database,
                priority = priority,
                throwOnSearchFailure = true,
            )?.takeUnless { isPlaceholder(it.id) } // Callers resolve the result again: a placeholder here would never end.
        if (resolved == null) markUnmatched(placeholderId) else resolvedIds[placeholderId] = resolved.id
        return resolved?.copy(thumbnailUrl = source.thumbnailUrl ?: resolved.thumbnailUrl)
    }
}
