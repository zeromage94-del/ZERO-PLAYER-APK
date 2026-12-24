/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.session

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.offline.Download
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarVoiceCommand
import re.muwmix.yuma.car.CarVoiceCommandParser
import re.muwmix.yuma.car.CarVoiceMusicFilter
import re.muwmix.yuma.constants.SongSortType
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.DownloadedTrack
import re.muwmix.yuma.download.DownloadedTrackCatalog
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata as AppMediaMetadata
import re.muwmix.yuma.playback.engine.extractMediaIdFromCacheKey
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

internal data class OfflineSongSearchResult(
    val items: List<MediaItem>,
    val count: Int,
)

internal class MediaLibrarySearchController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val downloadUtil: DownloadUtil,
        private val itemFactory: MediaLibraryItemFactory,
        private val downloadedTrackCatalog: DownloadedTrackCatalog,
    ) {
        private val scope = CoroutineScope(Dispatchers.Main) + SupervisorJob()

        /** Cancela o trabalho pendente quando o MusicService é destruído (o escopo não sobrevive a ele). */
        fun release() {
            scope.cancel()
        }
        private var pendingSearchJob: Job? = null
        private val onlineSearchItemCache = ConcurrentHashMap<String, MediaItem>()
        @Volatile private var cachedSearchResult: CachedSearchResult? = null

        private data class CachedSearchResult(
            val query: String,
            val items: List<MediaItem>,
            val timestamp: Long = System.currentTimeMillis(),
        )

        fun getOnlineItem(mediaId: String): MediaItem? = onlineSearchItemCache[mediaId]

        fun putOnlineItem(
            mediaId: String,
            item: MediaItem,
        ) {
            onlineSearchItemCache[mediaId] = item
        }

        fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> =
            Futures.immediateFuture(LibraryResult.ofVoid(params)).also {
                val q = query.trim()
                pendingSearchJob?.cancel()
                pendingSearchJob =
                    scope.launch(Dispatchers.IO) {
                        var resultCount: Int? = null
                        try {
                            if (q.isBlank()) {
                                cachedSearchResult = null
                                resultCount = 0
                            } else {
                                val items = executeSearch(q, MediaLibraryItemFactory.AUTO_BROWSE_LIMIT)
                                cachedSearchResult = CachedSearchResult(q, items)
                                resultCount = items.size
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Timber.tag("MediaLibrary").w(e, "Search failed for %s", q)
                            resultCount = 0
                        } finally {
                            val finalCount = resultCount ?: 0
                            withContext(NonCancellable + Dispatchers.Main) {
                                session.notifySearchResultChanged(browser, query, finalCount, params)
                            }
                        }
                    }
            }

        fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            scope.future(Dispatchers.IO) {
                val q = query.trim()
                val safePage = page.coerceAtLeast(0)
                val safePageSize = pageSize.coerceIn(1, 50)
                if (q.isBlank()) {
                    return@future LibraryResult.ofItemList(emptyList(), params)
                }

                val cached = cachedSearchResult
                val isCacheHit =
                    cached != null &&
                        cached.query == q &&
                        (System.currentTimeMillis() - cached.timestamp < SEARCH_CACHE_TTL_MS)

                val items =
                    if (isCacheHit) {
                        cached.items
                    } else {
                        val requested = (safePage + 1) * safePageSize
                        val searchLimit = max(requested, MediaLibraryItemFactory.AUTO_BROWSE_LIMIT)
                        val fetched = executeSearch(q, searchLimit)
                        cachedSearchResult = CachedSearchResult(q, fetched)
                        fetched
                    }

                val from = safePage * safePageSize
                if (from >= items.size) return@future LibraryResult.ofItemList(emptyList(), params)
                val to = min(from + safePageSize, items.size)

                LibraryResult.ofItemList(items.subList(from, to), params)
            }

        private data class OnlineSearchResults(
            val songs: List<MediaItem>,
            val albums: List<MediaItem>,
            val artists: List<MediaItem>,
        )

        suspend fun executeSearch(
            query: String,
            requested: Int,
        ): List<MediaItem> {
            val q = query.trim()
            if (q.isBlank() || requested <= 0) return emptyList()

            val items = ArrayList<MediaItem>(min(requested, 200))

            val offlineSongs = searchOfflineSongs(q, previewSize = requested)
            val existingSongIds =
                offlineSongs.items
                    .mapTo(HashSet(offlineSongs.items.size * 2), ::searchSongIdentity)
            val onlineResults = searchOnline(q, songLimit = requested)
            val onlineSongs =
                onlineResults.songs.filter { onlineItem ->
                    existingSongIds.add(searchSongIdentity(onlineItem))
                }
            onlineSongs.forEach { onlineSearchItemCache[it.mediaId] = it }
            onlineResults.albums.forEach { onlineSearchItemCache[it.mediaId] = it }
            onlineResults.artists.forEach { onlineSearchItemCache[it.mediaId] = it }
            val songBudget = (requested - onlineResults.albums.size - onlineResults.artists.size).coerceAtLeast(0)
            items +=
                interleaveMediaItems(
                    first = offlineSongs.items,
                    second = onlineSongs,
                ).take(songBudget)

            items += onlineResults.albums
            items += onlineResults.artists

            if (items.size < requested) {
                val remaining = requested - items.size
                val artists = database.searchArtists(q, previewSize = remaining).first()
                items +=
                    artists.map { artist ->
                        itemFactory.browsableMediaItem(
                            "${MediaLibraryTreeConstants.ARTIST}/${artist.id}",
                            artist.title,
                            context.resources.getQuantityString(
                                R.plurals.n_song,
                                artist.songCount,
                                artist.songCount,
                            ),
                            artist.thumbnailUrl?.toUri(),
                            MediaMetadata.MEDIA_TYPE_ARTIST,
                        )
                    }
            }

            if (items.size < requested) {
                val remaining = requested - items.size
                val albums = database.searchAlbums(q, previewSize = remaining).first()
                items +=
                    albums.map { album ->
                        itemFactory.browsableMediaItem(
                            "${MediaLibraryTreeConstants.ALBUM}/${album.id}",
                            album.title,
                            album.artists.joinToString { it.name },
                            album.thumbnailUrl?.toUri(),
                            MediaMetadata.MEDIA_TYPE_ALBUM,
                        )
                    }
            }

            if (items.size < requested) {
                val remaining = requested - items.size
                val playlists = database.searchPlaylists(q, previewSize = remaining).first()
                items +=
                    playlists.map { playlist ->
                        itemFactory.browsableMediaItem(
                            "${MediaLibraryTreeConstants.PLAYLIST}/${playlist.id}",
                            playlist.title,
                            context.resources.getQuantityString(
                                R.plurals.n_song,
                                playlist.songCount,
                                playlist.songCount,
                            ),
                            playlist.thumbnails.firstOrNull()?.toUri(),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        )
                    }
            }

            return items
        }

        suspend fun searchOfflineSongs(
            query: String,
            previewSize: Int,
        ): OfflineSongSearchResult {
            if (query.isBlank() || previewSize <= 0) {
                return OfflineSongSearchResult(
                    items = emptyList(),
                    count = 0,
                )
            }

            val librarySongs = database.searchSongs(query, previewSize = previewSize).first()
            val libraryIds = librarySongs.mapTo(HashSet(librarySongs.size)) { it.id }
            val cachedOnlySongs = searchCachedOnlySongs(query, excludeIds = libraryIds)

            return OfflineSongSearchResult(
                items =
                    interleaveMediaItems(
                        first = librarySongs.map { itemFactory.toLibraryMediaItem(it, MediaLibraryTreeConstants.SONG) },
                        second = cachedOnlySongs.take(previewSize).map { itemFactory.toLibraryMediaItem(it) },
                    ).take(previewSize),
                count = database.searchSongsCount(query) + cachedOnlySongs.size,
            )
        }

        private suspend fun searchCachedOnlySongs(
            query: String,
            excludeIds: Set<String> = emptySet(),
        ): List<Song> {
            val cachedIds = cachedSongIds()
            if (cachedIds.isEmpty()) return emptyList()

            val normalizedQuery = query.lowercase(Locale.getDefault())
            return cachedIds
                .chunked(500)
                .flatMap { database.getSongsByIds(it) }
                .asSequence()
                .filter { it.song.inLibrary == null }
                .filterNot { it.id in excludeIds }
                .filter {
                    it.song.title
                        .lowercase(Locale.getDefault())
                        .contains(normalizedQuery)
                }.sortedBy { it.song.title.lowercase(Locale.getDefault()) }
                .toList()
        }

        fun cachedSongIds(): List<String> {
            val completedDownloadIds =
                downloadUtil.downloads.value
                    .asSequence()
                    .filter { (_, download) -> download.state == Download.STATE_COMPLETED }
                    .map { (id, _) -> extractMediaIdFromCacheKey(id) }
            val downloadCacheIds =
                runCatching { downloadUtil.downloadCache.keys.asSequence() }
                    .getOrDefault(emptySequence())
                    .map(::extractMediaIdFromCacheKey)
            val playerCacheIds =
                runCatching { downloadUtil.playerCache.keys.asSequence() }
                    .getOrDefault(emptySequence())
                    .map(::extractMediaIdFromCacheKey)

            return sequenceOf(completedDownloadIds, downloadCacheIds, playerCacheIds)
                .flatten()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .toList()
        }

        fun interleaveMediaItems(
            first: List<MediaItem>,
            second: List<MediaItem>,
        ): List<MediaItem> {
            if (first.isEmpty()) return second
            if (second.isEmpty()) return first

            val merged = ArrayList<MediaItem>(first.size + second.size)
            val maxSize = maxOf(first.size, second.size)
            repeat(maxSize) { index ->
                first.getOrNull(index)?.let(merged::add)
                second.getOrNull(index)?.let(merged::add)
            }
            return merged
        }

        suspend fun resolveVoiceMediaItems(
            query: String,
            previewSize: Int = 50,
        ): List<MediaItem> {
            val parsed = CarVoiceCommandParser.parse(query)
            if (parsed is CarVoiceCommand.PlayPlaylist) {
                return resolveVoicePlaylistItems(parsed.query, previewSize)
            }
            if (parsed is CarVoiceCommand.PlayAlbum) {
                return resolveVoiceAlbumItems(parsed.query, previewSize)
            }
            val playCmd = parsed as? CarVoiceCommand.PlayQuery
            val cleanQuery = playCmd?.query ?: query.trim()
            if (cleanQuery.isBlank()) return emptyList()

            val preferOnline = playCmd?.preferOnline == true
            val offlineOnly = playCmd?.offlineOnly == true

            val scoredDownloads = searchPlayableDownloadedSongsScored(cleanQuery, previewSize)
            if (offlineOnly) return scoredDownloads.map { it.first }.take(previewSize)

            val topDownload = scoredDownloads.firstOrNull()

            // Se não há música baixada com match exato e o usuário falou o nome exato de uma playlist
            // salva na biblioteca (ex.: "Sentra tocar Tudão" sem dizer "playlist"), toca a playlist!
            if (!preferOnline && (topDownload == null || topDownload.second < 240)) {
                val exactPlaylistItems = findExactSavedPlaylistItems(cleanQuery, previewSize)
                if (exactPlaylistItems.isNotEmpty()) {
                    return exactPlaylistItems
                }
            }

            // Busca estritamente musical no YouTube Music:
            // - Em searchSummary, aceita apenas isTopResults e prateleiras de Músicas (bloqueando Episódios/Podcasts/Vídeos).
            // - Filtra todos os resultados via CarVoiceMusicFilter (sem podcasts, sem "história da música", sem idiomas não-latinos).
            val onlineSongs =
                runCatching {
                    withTimeoutOrNull(6_000L.milliseconds) {
                        coroutineScope {
                            val summaryDeferred =
                                async {
                                    runCatching {
                                        YouTube
                                            .searchSummary(query = cleanQuery, useAccountContext = false)
                                            .getOrNull()
                                            ?.summaries
                                            .orEmpty()
                                            .filter { CarVoiceMusicFilter.isAllowedSummaryShelf(it.title, it.isTopResults) }
                                            .flatMap { it.items }
                                            .filterIsInstance<SongItem>()
                                            .filter { song -> song.isValidVoiceMusic(cleanQuery) }
                                    }.getOrDefault(emptyList())
                                }
                            val filterSongsDeferred =
                                async {
                                    runCatching {
                                        YouTube
                                            .search(
                                                query = cleanQuery,
                                                filter = YouTube.SearchFilter.FILTER_SONG,
                                                useAccountContext = false,
                                            ).getOrNull()
                                            ?.items
                                            .orEmpty()
                                            .filterIsInstance<SongItem>()
                                            .filter { song -> song.isValidVoiceMusic(cleanQuery) }
                                    }.getOrDefault(emptyList())
                                }
                            val summaryHits = summaryDeferred.await()
                            val songHits = filterSongsDeferred.await()
                            (summaryHits + songHits).distinctBy { it.id }.take(VOICE_ONLINE_QUEUE_LIMIT)
                        }
                    }.orEmpty()
                }.getOrDefault(emptyList())

            val onlineMediaItems =
                onlineSongs.map { songItem ->
                    // Se o Principal Resultado do YouTube já está baixado em FLAC no aparelho,
                    // o próprio MusicServicePlayback (Local-First) toca o FLAC local automaticamente,
                    // mantendo capa HD e metadados oficiais!
                    songItem.toMediaItem()
                }
            onlineMediaItems.forEach { onlineSearchItemCache[it.mediaId] = it }

            val downloadedItems = scoredDownloads.map { it.first }
            val topOnline = onlineSongs.firstOrNull()

            // Se o Principal Resultado do YouTube já existe nos seus downloads (mesmo com sufixo Official Video/Remaster),
            // promove o download FLAC/local para #1 para tocar offline sem gastar internet!
            val topOnlineDownloadedMatch =
                if (!preferOnline && topOnline != null) {
                    val ytKey = voiceTrackKey(topOnline.title, topOnline.artists.joinToString(", ") { it.name })
                    val ytCleanTitle = CarVoiceMusicFilter.cleanTitleForLocalMatch(topOnline.title)
                    val ytCleanArtist = CarVoiceCommandParser.normalize(topOnline.artists.firstOrNull()?.name.orEmpty())
                    downloadedItems.firstOrNull { item ->
                        val localTitle = item.mediaMetadata.title?.toString().orEmpty()
                        val localArtist = item.mediaMetadata.artist?.toString().orEmpty()
                        voiceTrackKey(localTitle, localArtist) == ytKey ||
                            (
                                ytCleanTitle.isNotBlank() &&
                                    CarVoiceMusicFilter.cleanTitleForLocalMatch(localTitle) == ytCleanTitle &&
                                    (ytCleanArtist.isBlank() || CarVoiceCommandParser.normalize(localArtist).contains(ytCleanArtist))
                                )
                    }
                } else {
                    null
                }

            val ordered =
                when {
                    preferOnline -> dedupeVoiceMediaItems(onlineMediaItems + downloadedItems)
                    topOnlineDownloadedMatch != null ->
                        dedupeVoiceMediaItems(listOf(topOnlineDownloadedMatch) + downloadedItems + onlineMediaItems)
                    // Match forte nos downloads (título exato, prefixo ou título+artista baixados): toca FLAC/local offline em #1!
                    topDownload != null && topDownload.second >= 200 ->
                        dedupeVoiceMediaItems(downloadedItems + onlineMediaItems)
                    // Busca genérica sem match forte nos downloads: prioriza o Principal Resultado musical filtrado do YouTube.
                    onlineMediaItems.isNotEmpty() ->
                        dedupeVoiceMediaItems(onlineMediaItems + downloadedItems)
                    else -> downloadedItems
                }
            return ordered.take(previewSize)
        }

        private fun SongItem.isValidVoiceMusic(query: String): Boolean {
            val artistStr = artists.joinToString(", ") { it.name }
            val mvType = endpoint?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
            return CarVoiceMusicFilter.isValidMusicTrack(
                title = title,
                artist = artistStr,
                album = album?.name,
                durationSec = duration,
                musicVideoType = mvType,
                query = query,
            )
        }

        private suspend fun findExactSavedPlaylistItems(
            query: String,
            previewSize: Int,
        ): List<MediaItem> {
            val normQuery = CarVoiceCommandParser.normalize(query)
            if (normQuery.length < 3) return emptyList()
            val savedPlaylists = runCatching { database.playlistsByCreateDateAsc().first() }.getOrDefault(emptyList())
            val exact = savedPlaylists.firstOrNull { CarVoiceCommandParser.normalize(it.title) == normQuery } ?: return emptyList()
            val songs = runCatching { database.playlistSongs(exact.id).first() }.getOrDefault(emptyList())
            return songs.take(previewSize).map { it.song.toMediaItem() }
        }

        private suspend fun resolveVoicePlaylistItems(
            query: String,
            previewSize: Int,
        ): List<MediaItem> {
            val normQuery = CarVoiceCommandParser.normalize(query)
            if (normQuery.isBlank()) return emptyList()

            // Atalho direto por voz: "Sentra, tocar playlist downloads / baixadas / flac".
            if (normQuery in setOf("downloads", "download", "baixadas", "musicas baixadas", "flac", "offline", "locais")) {
                val downloaded =
                    runCatching { database.downloadedSongs().first() }.getOrDefault(emptyList()) +
                        runCatching { database.localSongs().first() }.getOrDefault(emptyList())
                val items = downloaded.distinctBy { it.song.id }.take(previewSize).map { it.toMediaItem() }
                if (items.isNotEmpty()) return items
            }

            // Atalho direto por voz: "Sentra, tocar playlist curtidas / favoritas".
            if (normQuery in setOf("curtidas", "musicas curtidas", "favoritas", "musicas favoritas", "liked", "liked songs", "favorites")) {
                val liked = runCatching { database.likedSongs(SongSortType.CREATE_DATE, descending = true).first() }.getOrDefault(emptyList())
                val items = liked.take(previewSize).map { it.toMediaItem() }
                if (items.isNotEmpty()) return items
            }

            // 1) Busca nas playlists salvas na biblioteca (locais, sincronizadas e Spotify).
            val allPlaylists =
                runCatching {
                    val direct = database.searchPlaylists(query, previewSize = 20).first()
                    val library = database.playlistsByCreateDateAsc().first()
                    (direct + library).distinctBy { it.id }
                }.getOrDefault(emptyList())

            val qTokens = normQuery.split(' ').filter { it.length >= 2 || normQuery.length <= 2 }
            val matchedPlaylist =
                allPlaylists
                    .mapNotNull { playlist ->
                        val titleNorm = CarVoiceCommandParser.normalize(playlist.title)
                        val titleTokens = titleNorm.split(' ').filter { it.length >= 2 }
                        val tokenHits = qTokens.count { token -> titleNorm.contains(token) }
                        val score =
                            when {
                                titleNorm == normQuery -> 300
                                titleNorm.startsWith(normQuery) -> 220
                                titleNorm.contains(normQuery) -> 180
                                qTokens.isNotEmpty() && tokenHits == qTokens.size -> 140
                                titleTokens.isNotEmpty() && titleTokens.all { normQuery.contains(it) } -> 125
                                qTokens.size >= 2 && tokenHits * 2 >= qTokens.size -> 90 + tokenHits * 10
                                else -> 0
                            }
                        if (score > 0) playlist to score else null
                    }.maxByOrNull { it.second }
                    ?.first

            if (matchedPlaylist != null) {
                val songs = runCatching { database.playlistSongs(matchedPlaylist.id).first() }.getOrDefault(emptyList())
                val items = songs.take(previewSize).map { it.song.toMediaItem() }
                if (items.isNotEmpty()) return items
            }

            // 1b) Se não existe playlist com esse nome, verifica álbum exato salvo na biblioteca (ex.: "Work" do Spotify).
            val matchedLocalAlbum =
                runCatching { database.searchAlbums(query, previewSize = 10).first() }
                    .getOrDefault(emptyList())
                    .firstOrNull { album -> CarVoiceCommandParser.normalize(album.title) == normQuery }
            if (matchedLocalAlbum != null) {
                val withSongs = runCatching { database.albumWithSongs(matchedLocalAlbum.id).first() }.getOrNull()
                val items = withSongs?.songs.orEmpty().take(previewSize).map { it.toMediaItem() }
                if (items.isNotEmpty()) return items
            }

            // 2) Fallback: playlist da comunidade/destaque no YouTube Music.
            val ytPlaylist =
                withTimeoutOrNull(6_000L.milliseconds) {
                    runCatching {
                        YouTube
                            .search(query, YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST, useAccountContext = false)
                            .getOrNull()
                            ?.items
                            .orEmpty()
                            .filterIsInstance<re.muwmix.yuma.innertube.models.PlaylistItem>()
                            .firstOrNull()
                    }.getOrNull()
                }
            if (ytPlaylist != null) {
                val page =
                    withTimeoutOrNull(6_000L.milliseconds) {
                        YouTube.playlist(ytPlaylist.id).getOrNull()
                    }
                val items = page?.songs.orEmpty().take(previewSize).map { it.toMediaItem() }
                if (items.isNotEmpty()) return items
            }
            return emptyList()
        }

        private suspend fun resolveVoiceAlbumItems(
            query: String,
            previewSize: Int,
        ): List<MediaItem> {
            val normQuery = CarVoiceCommandParser.normalize(query)
            if (normQuery.isBlank()) return emptyList()

            // 1) Álbum já presente na biblioteca local.
            val localAlbum =
                runCatching { database.searchAlbums(query, previewSize = 10).first() }
                    .getOrDefault(emptyList())
                    .firstOrNull()
            if (localAlbum != null) {
                val withSongs = runCatching { database.albumWithSongs(localAlbum.id).first() }.getOrNull()
                val items = withSongs?.songs.orEmpty().take(previewSize).map { it.toMediaItem() }
                if (items.isNotEmpty()) return items
            }

            // 2) Álbum oficial no YouTube Music.
            val ytAlbum =
                withTimeoutOrNull(6_000L.milliseconds) {
                    runCatching {
                        YouTube
                            .search(query, YouTube.SearchFilter.FILTER_ALBUM, useAccountContext = false)
                            .getOrNull()
                            ?.items
                            .orEmpty()
                            .filterIsInstance<AlbumItem>()
                            .firstOrNull()
                    }.getOrNull()
                }
            if (ytAlbum != null) {
                val page =
                    withTimeoutOrNull(6_000L.milliseconds) {
                        YouTube.album(ytAlbum.browseId, withSongs = true).getOrNull()
                    }
                val items = page?.songs.orEmpty().take(previewSize).map { it.toMediaItem() }
                if (items.isNotEmpty()) return items
            }
            return emptyList()
        }

        private suspend fun searchPlayableDownloadedSongsScored(
            query: String,
            limit: Int,
        ): List<Pair<MediaItem, Int>> {
            val catalog =
                downloadedTrackCatalog.tracks.value
                    ?: withTimeoutOrNull(1_500L.milliseconds) { downloadedTrackCatalog.current() }
            val allDbSongs =
                runCatching {
                    val direct = database.searchSongs(query, previewSize = limit).first()
                    val downloaded = database.downloadedSongs().first()
                    val local = database.localSongs().first()
                    (direct + downloaded + local).distinctBy { it.song.id }
                }.getOrDefault(emptyList())

            // Índices rápidos do Room para enriquecer os arquivos FLAC do catálogo com capa HD, duração e curtida.
            val dbById = allDbSongs.associateBy { it.song.id }
            val dbByTrackKey =
                allDbSongs
                    .sortedByDescending { if (!it.song.thumbnailUrl.isNullOrBlank()) 1 else 0 }
                    .associateBy { song ->
                        voiceTrackKey(song.song.title, song.artists.joinToString(", ") { it.name })
                    }

            val scoredCatalog =
                catalog?.localFiles.orEmpty()
                    .mapNotNull { track ->
                        if (track.uri == null) return@mapNotNull null
                        val score =
                            CarVoiceCommandParser.matchDownloadedScore(
                                query = query,
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                codec = track.codec,
                            )
                        if (score <= 0) null else track to score
                    }.sortedByDescending { it.second }

            val scoredDb =
                allDbSongs
                    .mapNotNull { song ->
                        val artist = song.artists.joinToString(", ") { it.name }
                        val score =
                            CarVoiceCommandParser.matchDownloadedScore(
                                query = query,
                                title = song.song.title,
                                artist = artist,
                                album = song.song.albumName.orEmpty(),
                            )
                        if (score <= 0) null else song to score
                    }.sortedByDescending { it.second }

            val result = ArrayList<Pair<MediaItem, Int>>(limit)
            val seenKeys = HashSet<String>()

            // 1) Arquivos locais FLAC/MP3 reais do catálogo, enriquecidos com os metadados e capa do Room.
            for ((track, score) in scoredCatalog) {
                val uri = track.uri ?: continue
                val uriStr = uri.toString()
                val dedupeKey = voiceTrackKey(track.title, track.artist)
                if (!seenKeys.add(dedupeKey)) continue
                val roomSong = dbById[uriStr] ?: dbByTrackKey[dedupeKey]
                val item =
                    if (roomSong != null) {
                        roomSong.toMediaItem()
                    } else {
                        track.toPlayableMediaItem(uriStr)
                    }
                result += item to score
                if (result.size >= limit) return result
            }

            // 2) Faixas do banco (downloads YouTube Music ou biblioteca local indexada).
            for ((song, score) in scoredDb) {
                val artist = song.artists.joinToString(", ") { it.name }
                val dedupeKey = voiceTrackKey(song.song.title, artist)
                if (!seenKeys.add(dedupeKey)) continue
                result += song.toMediaItem() to score
                if (result.size >= limit) return result
            }
            return result
        }

        private fun DownloadedTrack.toPlayableMediaItem(uriStr: String): MediaItem {
            val albumArtFallback = resolveMediaStoreAlbumArt(uriStr)
            return AppMediaMetadata(
                id = uriStr,
                title = title,
                artists = listOfNotNull(artist.takeIf(String::isNotBlank)).map { AppMediaMetadata.Artist(id = null, name = it) },
                duration = durationSec ?: -1,
                thumbnailUrl = albumArtFallback,
                album = album.takeIf(String::isNotBlank)?.let { AppMediaMetadata.Album(id = "", title = it) },
            ).toMediaItem()
        }

        private fun resolveMediaStoreAlbumArt(uriStr: String): String? =
            runCatching {
                val uri = uriStr.toUri()
                if (uri.authority != android.provider.MediaStore.AUTHORITY) return@runCatching null
                context.contentResolver.query(
                    uri,
                    arrayOf(android.provider.MediaStore.Audio.Media.ALBUM_ID),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) {
                        val albumId = cursor.getLong(0)
                        if (albumId > 0L) {
                            android.content.ContentUris
                                .withAppendedId("content://media/external/audio/albumart".toUri(), albumId)
                                .toString()
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
            }.getOrNull()

        private fun dedupeVoiceMediaItems(items: List<MediaItem>): List<MediaItem> {
            val seen = HashSet<String>(items.size * 2)
            val out = ArrayList<MediaItem>(items.size)
            for (item in items) {
                val title = item.mediaMetadata.title?.toString().orEmpty()
                val artist = item.mediaMetadata.artist?.toString().orEmpty()
                val key = voiceTrackKey(title, artist).ifBlank { item.mediaId }
                if (seen.add(key)) out += item
            }
            return out
        }

        private fun voiceTrackKey(title: String, artist: String): String =
            "${CarVoiceMusicFilter.cleanTitleForLocalMatch(title)}|${CarVoiceCommandParser.normalize(artist.substringBefore(','))}"

        fun searchSongIdentity(item: MediaItem): String = item.mediaId.removePrefix("${MediaLibraryTreeConstants.SONG}/")

        private suspend fun searchOnline(
            query: String,
            songLimit: Int,
            albumLimit: Int = ONLINE_ALBUM_ARTIST_LIMIT,
            artistLimit: Int = ONLINE_ALBUM_ARTIST_LIMIT,
        ): OnlineSearchResults {
            if (query.isBlank() || songLimit <= 0) {
                return OnlineSearchResults(emptyList(), emptyList(), emptyList())
            }
            return withTimeoutOrNull(6_000L.milliseconds) {
                coroutineScope {
                    val songsDeferred =
                        async {
                            runCatching {
                                YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()?.items.orEmpty()
                            }.getOrDefault(emptyList())
                                .asSequence()
                                .filterIsInstance<SongItem>()
                                .distinctBy { it.id }
                                .take(songLimit)
                                .map { itemFactory.toLibraryMediaItem(it) }
                                .toList()
                        }
                    val albumsDeferred =
                        async {
                            runCatching {
                                YouTube.search(query, YouTube.SearchFilter.FILTER_ALBUM).getOrNull()?.items.orEmpty()
                            }.getOrDefault(emptyList())
                                .asSequence()
                                .filterIsInstance<AlbumItem>()
                                .distinctBy { it.browseId }
                                .take(albumLimit)
                                .map { album ->
                                    itemFactory.browsableMediaItem(
                                        id = "${MediaLibraryTreeConstants.ONLINE_ALBUM}/${album.browseId}",
                                        title = album.title,
                                        subtitle = album.artists?.joinToString { it.name },
                                        iconUri = album.thumbnail.toUri(),
                                        mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                                    )
                                }.toList()
                        }
                    val artistsDeferred =
                        async {
                            runCatching {
                                YouTube.search(query, YouTube.SearchFilter.FILTER_ARTIST).getOrNull()?.items.orEmpty()
                            }.getOrDefault(emptyList())
                                .asSequence()
                                .filterIsInstance<ArtistItem>()
                                .distinctBy { it.id }
                                .take(artistLimit)
                                .map { artist ->
                                    itemFactory.browsableMediaItem(
                                        id = "${MediaLibraryTreeConstants.ONLINE_ARTIST}/${artist.id}",
                                        title = artist.title,
                                        subtitle = artist.monthlyListenerCountText ?: artist.subscriberCountText,
                                        iconUri = artist.thumbnail?.toUri(),
                                        mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                                    )
                                }.toList()
                        }
                    OnlineSearchResults(
                        songs = songsDeferred.await(),
                        albums = albumsDeferred.await(),
                        artists = artistsDeferred.await(),
                    )
                }
            } ?: OnlineSearchResults(emptyList(), emptyList(), emptyList())
        }

        suspend fun searchOnlineSongs(
            query: String,
            previewSize: Int,
        ): List<MediaItem> {
            if (query.isBlank() || previewSize <= 0) return emptyList()
            return withTimeoutOrNull(6_000L.milliseconds) {
                YouTube
                    .search(query, YouTube.SearchFilter.FILTER_SONG)
                    .getOrNull()
                    ?.items
                    .orEmpty()
                    .asSequence()
                    .filterIsInstance<SongItem>()
                    .distinctBy { it.id }
                    .take(previewSize)
                    .map { song ->
                        itemFactory.toLibraryMediaItem(song)
                    }.toList()
            } ?: emptyList()
        }

        companion object {
            private const val SEARCH_CACHE_TTL_MS = 30_000L
            private const val ONLINE_ALBUM_ARTIST_LIMIT = 6
            private const val VOICE_ONLINE_QUEUE_LIMIT = 15
        }
    }
