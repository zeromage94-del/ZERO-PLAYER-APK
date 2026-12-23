/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SpotifyMatchEntity
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.spotify.mapping.SpotifyEntityMapper
import re.muwmix.yuma.spotify.mapping.SpotifyQueryBuilder
import re.muwmix.yuma.spotify.matching.SpotifySearchScorer
import re.muwmix.yuma.spotify.matching.TrackMatcher
import re.muwmix.yuma.spotify.matching.TrackQuery
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.LikeSourceResolver
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

object SpotifyPlaybackResolver {
    private const val CACHE_MAX_SIZE = 512

    private const val EXPLICIT_PREFERENCE_SINCE_MS = 1_793_232_000_000L

    // Until this date (2026-12-20) matches were searched with the account, and YouTube can leave the
    // original out of those results: what was stored may be a cover or karaoke.
    private const val ACCOUNT_SEARCH_UNTIL_MS = 1_797_724_800_000L
    private const val SONG_LOOKUP_CHUNK = 500
    private const val YIELD_MS = 100L
    private const val BACKGROUND_YIELD_MS = 250L

    private const val BACKGROUND_SPACING_MS = 2_500L

    // Download de playlist pedido pelo usuário: algumas buscas ao mesmo tempo, com pausa curta.
    private const val USER_BATCH_SPACING_MS = 400L

    private val matcher = TrackMatcher()
    private val scorer = SpotifySearchScorer(matcher)

    private val searchSemaphore = Semaphore(4)
    private val upcomingSemaphore = Semaphore(2)
    private val backgroundSemaphore = Semaphore(1)
    private val userBatchSemaphore = Semaphore(3)

    /** Buscas de "baixar playlist": limite adaptativo (4 → até 6; cai para 2 com erro). */
    private val userBatchLimiter = AdaptiveLimiter(min = 2, max = 6, initial = 4)

    /**
     * Só para medir antes × depois no mesmo APK (build debug): true volta ao modo antigo,
     * 3 buscas fixas com 400 ms de pausa.
     */
    @Volatile var legacyBatchForBenchmark: Boolean = false
    private val playingSearches = AtomicInteger(0)
    private val upcomingSearches = AtomicInteger(0)

    private val mutex = Mutex()
    private val cache =
        object : LinkedHashMap<String, MediaMetadata>(CACHE_MAX_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaMetadata>?): Boolean = size > CACHE_MAX_SIZE
        }

    @Volatile
    private var databaseRef: MusicDatabase? = null

    fun attachDatabase(database: MusicDatabase) {
        databaseRef = database
    }

    fun database(): MusicDatabase? = databaseRef

    suspend fun resolveStoredPlaceholders(items: List<MediaMetadata>): Map<String, MediaMetadata> =
        withContext(Dispatchers.IO) {
            val db = databaseRef ?: return@withContext emptyMap()
            val bySpotifyId =
                items
                    .filter { SpotifyPlaceholders.isPlaceholder(it.id) }
                    .associateBy { LikeSourceResolver.extractCleanSpotifyId(it.id).orEmpty() }
            if (bySpotifyId.isEmpty()) return@withContext emptyMap()

            val matches = db.getSpotifyMatches(bySpotifyId.keys.toList())
            val songs =
                matches
                    .map { it.youtubeId }
                    .distinct()
                    .chunked(SONG_LOOKUP_CHUNK)
                    .flatMap { ids -> db.getSongsByIds(ids) }
                    .associateBy { it.id }

            buildMap {
                matches.forEach { match ->
                    val source = bySpotifyId[match.spotifyId] ?: return@forEach
                    val song = songs[match.youtubeId]
                    if (!match.isManualOverride &&
                        !isStoredMatchPlausible(
                            title = source.title,
                            artists = source.artists.map { it.name },
                            durationSec = source.duration.toLong(),
                            explicit = source.explicit,
                            match = match,
                            song = song,
                        )
                    ) {
                        Timber.tag("SpotifyMatching").w("Ignoring stored match '%s' -> '%s'", source.title, song?.song?.title ?: match.title)
                        return@forEach
                    }
                    if (needsRecheck(match, source.artists.map { it.name }, source.explicit, song)) return@forEach
                    val matched = song?.toMediaMetadata()
                    val resolvedArtists =
                        matched?.artists?.takeIf { it.any { a -> SpotifyPageTargets.isYouTubeArtistId(a.id) } }
                            ?: matched?.artists?.takeIf { it.isNotEmpty() }
                            ?: source.artists
                    val resolvedAlbum =
                        matched?.album?.takeIf { SpotifyPageTargets.isYouTubeAlbumId(it.id) }
                            ?: source.album
                            ?: matched?.album
                    put(
                        source.id,
                        (matched ?: source.copy(id = match.youtubeId)).copy(
                            title = song?.song?.title ?: source.title,
                            artists = resolvedArtists,
                            thumbnailUrl = source.thumbnailUrl ?: song?.song?.thumbnailUrl,
                            duration = if (source.duration > 0) source.duration else song?.song?.duration ?: -1,
                            album = resolvedAlbum,
                            spotifyTrackId = match.spotifyId,
                        ),
                    )
                }
            }
        }

    private fun needsRecheck(
        match: SpotifyMatchEntity,
        artists: List<String>,
        explicit: Boolean,
        song: Song?,
    ): Boolean {
        if (match.isManualOverride) return false
        if (explicit && match.cachedAt < EXPLICIT_PREFERENCE_SINCE_MS) return true
        val credited = song != null && scorer.isCreditedTo(artists.joinToString(", "), song.artists.map { it.name })
        return match.cachedAt < ACCOUNT_SEARCH_UNTIL_MS && !credited
    }

    private fun isStoredMatchPlausible(
        title: String,
        artists: List<String>,
        durationSec: Long?,
        explicit: Boolean,
        match: SpotifyMatchEntity,
        song: Song?,
    ): Boolean =
        scorer.isPlausibleMatch(
            trackTitle = title,
            trackArtists = artists,
            trackDurationSec = durationSec,
            candidateTitle = song?.song?.title ?: match.title,
            candidateArtists = song?.artists?.map { it.name } ?: listOf(match.artist).filter { it.isNotBlank() },
            candidateDurationSec = song?.song?.duration?.toLong(),
            trackExplicit = explicit,
            candidateExplicit = song?.song?.explicit,
        )

    /** A partir de agora [song] toca no lugar da faixa [spotifyId] do Spotify. A busca automática não desfaz. */
    suspend fun chooseVersion(
        spotifyId: String,
        song: SongItem,
        database: MusicDatabase,
    ) = withContext(Dispatchers.IO) {
        val key = LikeSourceResolver.extractCleanSpotifyId(spotifyId) ?: spotifyId
        val isrc = database.getSpotifyMatch(key)?.isrc
        database.withTransaction {
            insert(song.toMediaMetadata())
            insert(
                SpotifyMatchEntity(
                    spotifyId = key,
                    youtubeId = song.id,
                    title = song.title,
                    artist = song.artists.joinToString(" ") { it.name },
                    matchScore = 1.0,
                    isManualOverride = true,
                    isrc = isrc,
                ),
            )
        }
        forgetCached(key, spotifyId)
    }

    /** Volta para a versão que o app acha sozinho. */
    suspend fun forgetVersion(
        spotifyId: String,
        database: MusicDatabase,
    ) = withContext(Dispatchers.IO) {
        val key = LikeSourceResolver.extractCleanSpotifyId(spotifyId) ?: spotifyId
        database.forgetSpotifyMatch(key)
        forgetCached(key, spotifyId)
    }

    private suspend fun forgetCached(vararg ids: String) = mutex.withLock { ids.forEach(cache::remove) }

    suspend fun resolveToMediaItem(
        track: SpotifyTrack,
        database: MusicDatabase? = null,
    ): MediaItem? = resolveToMetadata(track, database)?.toMediaItem()

    suspend fun resolveToMetadata(
        track: SpotifyTrack,
        database: MusicDatabase? = null,
        priority: MatchPriority = MatchPriority.PLAYING,
        throwOnSearchFailure: Boolean = false,
    ): MediaMetadata? =
        withContext(Dispatchers.IO) {
            val db = database ?: databaseRef
            if (database != null && databaseRef == null) {
                databaseRef = database
            }

            val rawSpotifyId = LikeSourceResolver.extractCleanSpotifyId(track.id).orEmpty()

            mutex.withLock {
                (cache[rawSpotifyId] ?: cache[track.id])?.let { cached ->
                    Timber.tag("SpotifyMatching").d("CACHE HIT: '${track.name}' -> YT ${cached.id}")
                    return@withContext cached
                }
            }

            var storedFallback: MediaMetadata? = null
            var storedMatch: SpotifyMatchEntity? = null
            if (db != null) {
                val match =
                    if (rawSpotifyId.isNotBlank()) {
                        db.getSpotifyMatch(rawSpotifyId) ?: db.getSpotifyMatch(track.id)
                    } else {
                        db.getSpotifyMatch(track.id)
                    }
                val dbSong = match?.let { db.getSongByIdBlocking(it.youtubeId) }
                val implausible =
                    match != null &&
                        !match.isManualOverride &&
                        !isStoredMatchPlausible(
                            title = track.name,
                            artists = track.artists.map { it.name },
                            durationSec = track.durationMs / 1000L,
                            explicit = track.explicit,
                            match = match,
                            song = dbSong,
                        )
                if (implausible) {
                    Timber.tag("SpotifyMatching").w(
                        "Ignoring stored match '${track.name}' -> '${dbSong?.song?.title ?: match?.title}': does not look like the same song",
                    )
                }
                if (match != null && !implausible) {
                    val metadata =
                        if (dbSong != null) {
                            val dbMetadata = dbSong.toMediaMetadata()
                            val dbAlbum = dbMetadata.album?.takeIf { SpotifyPageTargets.isYouTubeAlbumId(it.id) }
                            val dbArtists =
                                dbMetadata.artists.takeIf { it.any { a -> SpotifyPageTargets.isYouTubeArtistId(a.id) } }
                                    ?: dbMetadata.artists.takeIf { it.isNotEmpty() }
                            dbMetadata.copy(
                                thumbnailUrl = SpotifyEntityMapper.getTrackThumbnail(track) ?: dbSong.song.thumbnailUrl,
                                duration =
                                    when {
                                        // A versão escolhida pode ser a ao vivo ou a estendida: vale o tempo dela.
                                        match.isManualOverride && dbSong.song.duration > 0 -> dbSong.song.duration
                                        track.durationMs > 0 -> track.durationMs / 1000
                                        else -> dbSong.song.duration
                                    },
                                artists = dbArtists ?: track.artists.map { MediaMetadata.Artist(id = it.id, name = it.name) },
                                album =
                                    dbAlbum
                                        ?: track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) }
                                        ?: dbMetadata.album,
                                explicit = track.explicit || dbSong.song.explicit,
                                spotifyTrackId = track.id.takeIf(String::isNotBlank),
                                isrc = track.externalIds?.isrc?.takeIf { it.isNotBlank() } ?: match.isrc ?: dbSong.song.isrc,
                            )
                        } else {
                            MediaMetadata(
                                id = match.youtubeId,
                                title = track.name,
                                artists = track.artists.map { MediaMetadata.Artist(id = it.id, name = it.name) },
                                duration = if (track.durationMs > 0) track.durationMs / 1000 else -1,
                                thumbnailUrl = SpotifyEntityMapper.getTrackThumbnail(track),
                                album = track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) },
                                explicit = track.explicit,
                                spotifyTrackId = track.id.takeIf(String::isNotBlank),
                                isrc = track.externalIds?.isrc?.takeIf { it.isNotBlank() } ?: match.isrc,
                            )
                        }

                    if (needsRecheck(match, track.artists.map { it.name }, track.explicit, dbSong)) {
                        Timber.tag("SpotifyMatching").d("RECHECK '${track.name}': stored by an older search")
                        storedFallback = metadata
                        storedMatch = match
                    } else {
                        mutex.withLock {
                            cache[track.id] = metadata
                            if (rawSpotifyId.isNotBlank()) {
                                cache[rawSpotifyId] = metadata
                            }
                        }
                        Timber.tag("SpotifyMatching").d("DB MATCH HIT: '${track.name}' -> YT ${metadata.id}")
                        return@withContext metadata
                    }
                }
            }

            val artistsList = track.artists.map { collapseSpacedLetters(it.name) }.filter { it.isNotBlank() }
            val queryArtist = artistsList.joinToString(", ")
            Timber.tag("SpotifyMatching").d(
                "INPUT: title='${track.name}', artists=[$queryArtist], dur=${track.durationMs}ms, " +
                "isrc=${track.externalIds?.isrc}, explicit=${track.explicit}",
            )

            val query =
                SpotifyQueryBuilder.buildSearchQuery(
                    track.copy(artists = track.artists.map { it.copy(name = collapseSpacedLetters(it.name)) }),
                )
            Timber.tag("SpotifyMatching").d("QUERY: '$query'")

            val trackQuery =
                TrackQuery(
                    artist = queryArtist,
                    title = track.name,
                    album = track.album?.name,
                    isrc = track.externalIds?.isrc,
                    durationMs = track.durationMs.toLong(),
                    explicit = track.explicit,
                )

            val rawTitle = track.name.trim()
            val cleanMixTitle = MIX_SUFFIX_REGEX.replace(rawTitle, "").trim()
            val artistAndTitle = "${artistsList.joinToString(" ")} $rawTitle".trim()
            val artistAndCleanTitle = "${artistsList.joinToString(" ")} $cleanMixTitle".trim()
            val attempts =
                buildList {
                    add(query to SearchMode.SONGS)
                    if (rawTitle.isNotBlank()) {
                        add(artistAndTitle to SearchMode.SUMMARY)
                        add(rawTitle to SearchMode.SONGS)
                        if (cleanMixTitle.isNotBlank() && !cleanMixTitle.equals(rawTitle, ignoreCase = true)) {
                            add(artistAndCleanTitle to SearchMode.SONGS)
                        }
                        add(artistAndTitle to SearchMode.VIDEOS)
                        if (cleanMixTitle.isNotBlank() && !cleanMixTitle.equals(rawTitle, ignoreCase = true)) {
                            add(artistAndCleanTitle to SearchMode.VIDEOS)
                        }
                    }
                }.distinct()

            val failedSearches = AtomicInteger()
            val lastFailure = AtomicReference<Throwable?>()

            fun pickExact(candidates: List<SongItem>): SpotifySearchScorer.CandidateDecision<SongItem>? =
                scorer
                    .pickGeneric(
                        track = trackQuery,
                        candidates = candidates.filter { (it.duration ?: 0) > 0 },
                        titleOf = { it.title },
                        artistsOf = { it.artists.map { a -> a.name } },
                        durationMsOf = { (it.duration ?: 0) * 1000L },
                        explicitOf = { it.explicit },
                    ).takeIf { it.accepted != null }

            fun pickClosest(candidates: List<SongItem>): SpotifySearchScorer.CandidateDecision<SongItem>? =
                scorer.pickByTokenOverlap(
                    track = trackQuery,
                    candidates = candidates,
                    explicitOf = { it.explicit },
                    titleOf = { it.title },
                    artistsOf = { it.artists.map { a -> a.name } },
                    durationMsOf = { (it.duration ?: 0) * 1000L },
                )

            suspend fun executeSearch(
                searchText: String,
                mode: SearchMode,
                useAccountContext: Boolean,
            ) = when (mode) {
                SearchMode.SONGS ->
                    YouTube
                        .search(
                            query = searchText,
                            filter = YouTube.SearchFilter.FILTER_SONG,
                            useAccountContext = useAccountContext,
                        )
                        .map { it.items }
                SearchMode.SUMMARY ->
                    YouTube
                        .searchSummary(query = searchText, useAccountContext = useAccountContext)
                        .map { page -> page.summaries.flatMap { it.items } }
                SearchMode.VIDEOS ->
                    YouTube
                        .search(
                            query = searchText,
                            filter = YouTube.SearchFilter.FILTER_VIDEO,
                            useAccountContext = useAccountContext,
                        )
                        .map { it.items }
            }

            suspend fun search(
                searchText: String,
                mode: SearchMode,
            ): SpotifySearchScorer.CandidateDecision<SongItem>? {
                // Signed in, YouTube can leave the original out of the results and only list covers and
                // karaoke. The account is asked only when the plain search has no exact match.
                var fallback: SpotifySearchScorer.CandidateDecision<SongItem>? = null
                var lastError: Throwable? = null
                var answered = false
                for (useAccountContext in listOf(false, true)) {
                    val results = executeSearch(searchText, mode, useAccountContext)
                    results.exceptionOrNull()?.let {
                        lastError = it
                        continue
                    }
                    answered = true
                    val candidates = results.getOrNull().orEmpty().filterIsInstance<SongItem>().distinctBy { it.id }
                    pickExact(candidates)?.let { return it }
                    if (fallback == null) fallback = pickClosest(candidates)
                }
                if (!answered) {
                    lastFailure.set(lastError)
                    failedSearches.incrementAndGet()
                }
                return fallback
            }

            suspend fun searchOneByOne() =
                attempts.firstNotNullOfOrNull { (searchText, mode) ->
                    search(searchText, mode)?.takeIf { it.accepted != null }
                }

            val decision =
                when (priority) {
                    MatchPriority.PLAYING -> {
                        playingSearches.incrementAndGet()
                        try {
                            searchSemaphore.withPermit { searchOneByOne() }
                        } finally {
                            playingSearches.decrementAndGet()
                        }
                    }
                    MatchPriority.UPCOMING ->
                        upcomingSemaphore.withPermit {
                            while (playingSearches.get() > 0) delay(YIELD_MS)
                            upcomingSearches.incrementAndGet()
                            try {
                                searchOneByOne()
                            } finally {
                                upcomingSearches.decrementAndGet()
                            }
                        }
                    MatchPriority.USER_BATCH ->
                        if (legacyBatchForBenchmark) {
                            userBatchSemaphore.withPermit {
                                while (playingSearches.get() > 0) delay(YIELD_MS)
                                searchOneByOne().also { delay(USER_BATCH_SPACING_MS) }
                            }
                        } else {
                            userBatchLimiter.withPermit {
                                // Quem está tocando agora sempre passa na frente do lote.
                                while (playingSearches.get() > 0) delay(YIELD_MS)
                                searchOneByOne().also {
                                    userBatchLimiter.report(success = failedSearches.get() == 0)
                                    delay(userBatchLimiter.spacingMs)
                                }
                            }
                        }
                    MatchPriority.BACKGROUND ->
                        backgroundSemaphore.withPermit {
                            while (playingSearches.get() > 0 || upcomingSearches.get() > 0) delay(BACKGROUND_YIELD_MS)
                            searchOneByOne().also { delay(BACKGROUND_SPACING_MS) }
                        }
                }

            val (best, score) =
                decision?.accepted?.let { it to decision.score } ?: run {
                    storedFallback?.let { fallback ->
                        if (failedSearches.get() == 0) {
                            storedMatch?.let { db?.insert(it.copy(cachedAt = System.currentTimeMillis())) }
                        }
                        mutex.withLock {
                            cache[track.id] = fallback
                            if (rawSpotifyId.isNotBlank()) cache[rawSpotifyId] = fallback
                        }
                        return@withContext fallback
                    }
                    if (throwOnSearchFailure && failedSearches.get() > 0) {
                        throw IOException(
                            "YouTube search failed for '${track.name}' (${failedSearches.get()} requests)",
                            lastFailure.get(),
                        )
                    }
                    Timber.tag("SpotifyMatching").w("REJECTED '${track.name}': no candidate was accepted")
                    return@withContext null
                }
            Timber.tag("SpotifyMatching").i(
                "ACCEPTED '${track.name}' -> YT id=${best.id}, title='${best.title}', score=$score",
            )

            val bestMetadata = best.toMediaMetadata()
            val bestAlbum = bestMetadata.album?.takeIf { SpotifyPageTargets.isYouTubeAlbumId(it.id) }
            val bestArtists =
                bestMetadata.artists.takeIf { it.any { a -> SpotifyPageTargets.isYouTubeArtistId(a.id) } }
                    ?: bestMetadata.artists.takeIf { it.isNotEmpty() }
            val metadata =
                bestMetadata.copy(
                    artists = bestArtists ?: track.artists.map { MediaMetadata.Artist(id = it.id, name = it.name) },
                    thumbnailUrl = SpotifyEntityMapper.getTrackThumbnail(track) ?: best.thumbnail,
                    duration = if (track.durationMs > 0) track.durationMs / 1000 else best.duration ?: -1,
                    explicit = track.explicit || best.explicit,
                    album =
                        bestAlbum
                            ?: track.album?.let { MediaMetadata.Album(id = it.id, title = it.name) }
                            ?: bestMetadata.album,
                    spotifyTrackId = track.id.takeIf(String::isNotBlank),
                    isrc = track.externalIds?.isrc?.takeIf(String::isNotBlank) ?: bestMetadata.isrc,
                )

            Timber.tag("SpotifyMatching").d(
                "PLAYER OUTPUT: id=${metadata.id}, title='${metadata.title}', artists='${metadata.artists.joinToString { it.name }}', " +
                "dur=${metadata.duration}s, isrc=${metadata.isrc}, explicit=${metadata.explicit}",
            )

            mutex.withLock {
                cache[track.id] = metadata
                if (rawSpotifyId.isNotBlank()) {
                    cache[rawSpotifyId] = metadata
                }
            }

            val matchKey = if (rawSpotifyId.isNotBlank()) rawSpotifyId else track.id
            val existingMatch = db?.getSpotifyMatch(matchKey)
            if (existingMatch == null || !existingMatch.isManualOverride) {
                db?.insert(
                    SpotifyMatchEntity(
                        spotifyId = matchKey,
                        youtubeId = metadata.id,
                        title = track.name,
                        artist = track.artists.joinToString(" ") { it.name },
                        matchScore = score,
                        isrc = metadata.isrc,
                    ),
                )
            }

            metadata
        }
}

enum class MatchPriority {
    PLAYING,

    UPCOMING,

    BACKGROUND,

    /** Download de playlist pedido pelo usuário: mais rápido que BACKGROUND, cede para o que está tocando. */
    USER_BATCH,
}

private enum class SearchMode { SONGS, SUMMARY, VIDEOS }

private val MIX_SUFFIX_REGEX =
    Regex("""\s*[-–(\[]\s*(main|original|club|extended|radio|dub)\s*(mix|edit|version)\s*[)\]]?\s*$""", RegexOption.IGNORE_CASE)

private val SPACED_LETTERS = Regex("(?<![\\p{L}\\p{N}])(?:[\\p{L}\\p{N}] ){2,}[\\p{L}\\p{N}](?![\\p{L}\\p{N}])")

internal fun collapseSpacedLetters(name: String): String =
    SPACED_LETTERS.replace(name) { match -> match.value.replace(" ", "") }.trim()
