package re.muwmix.yuma.downloads

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadCanceller
import re.muwmix.yuma.download.DownloadFailureReason
import re.muwmix.yuma.download.DownloadFallbackGuard
import re.muwmix.yuma.download.DownloadFallbackPolicy
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.FlacQueueState
import re.muwmix.yuma.download.OfflineAuditReport
import re.muwmix.yuma.download.OfflineConsistencyAuditor
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.download.cancelQobuzDownloads
import re.muwmix.yuma.download.unfinishedDownloadIds
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.spotify.MatchPriority
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.models.SpotifySimpleAlbum
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadRepositorySnapshot(
    val songs: List<Song>,
    val albums: List<Album>,
    val playlists: List<Playlist>,
    val playlistSongMaps: List<PlaylistSongMap>,
    val downloads: Map<String, Download>,
    val failureReasons: Map<String, DownloadFailureReason> = emptyMap(),
)

interface DownloadRepository {
    fun observeDownloads(): Flow<DownloadRepositorySnapshot>

    fun pause(songIds: Collection<String>)

    fun resume(songIds: Collection<String>)

    fun retryFailed(songIds: Collection<String>)

    /** Queues again every Qobuz track that failed. */
    suspend fun retryFailedQobuz()

    suspend fun retryFailedQobuzTrack(songId: String) = Unit

    suspend fun fallbackQobuzTrackToYouTube(item: QobuzFailedItem): Boolean = false

    fun dismissFailedQobuzTrack(songId: String) = Unit

    suspend fun pauseQobuzQueue() = Unit

    suspend fun resumeQobuzQueue() = Unit

    fun cancelQobuzTrack(songId: String) = Unit

    suspend fun auditOfflineConsistency(): OfflineAuditReport? = null

    fun remove(songIds: Collection<String>)

    /** Removes the ones that have not finished; downloaded songs are kept. */
    fun cancel(songIds: Collection<String>)

    /** Qobuz downloads waiting or running. */
    fun observeQobuzQueue(): Flow<QobuzQueueUiModel>

    suspend fun cancelQobuzQueue()

    /** Cancels what has not finished in every source and removes the download notifications. */
    suspend fun cancelAll()

    /** IDs de faixas baixadas no YouTube via fallback automático do Qobuz. */
    fun observeFallbackBadgeIds(): Flow<Set<String>> = flowOf(emptySet())

    /** Reenfileira faixas de fallback no Qobuz (sem loop de fallback) para tentar upgrade em FLAC. */
    suspend fun upgradeFallbackToFlac(songIds: Collection<String>): Int = 0

    /** Faixas cujo último download FLAC falhou porque o Qobuz não tem a faixa (fica até o WorkManager limpar). */
    fun observeQobuzUnavailableIds(): Flow<Set<String>> = flowOf(emptySet())

    /** Bitmask de [androidx.media3.exoplayer.scheduler.Requirements] aguardados (Wi-Fi / carregador). */
    fun observeNotMetRequirements(): Flow<Int> = flowOf(0)
}

@Singleton
class Media3DownloadRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val downloadUtil: DownloadUtil,
        private val downloadCanceller: DownloadCanceller,
    ) : DownloadRepository {
        @OptIn(FlowPreview::class)
        override fun observeDownloads(): Flow<DownloadRepositorySnapshot> =
            combine(
                database.allSongs().onStart { emit(emptyList()) },
                database.allAlbumsForDownloads().onStart { emit(emptyList()) },
                database.allPlaylistsForDownloads().onStart { emit(emptyList()) },
                database.allPlaylistSongMapsForDownloads().onStart { emit(emptyList()) },
            ) { songs, albums, playlists, playlistSongMaps ->
                DownloadRepositorySnapshot(
                    songs = songs,
                    albums = albums,
                    playlists = playlists,
                    playlistSongMaps = playlistSongMaps,
                    downloads = emptyMap(),
                )
            }.combine(
                combine(
                    downloadUtil.downloadsWithProgress
                        .sample(350L)
                        .onStart { emit(downloadUtil.downloads.value) }
                        .distinctUntilChanged(),
                    downloadUtil.failureReasons,
                ) { downloads, failureReasons -> downloads to failureReasons },
            ) { snapshot, (downloads, failureReasons) ->
                snapshot.copy(
                    downloads = downloads,
                    failureReasons = failureReasons,
                )
            }.flowOn(Dispatchers.IO)

        override fun pause(songIds: Collection<String>) {
            songIds.distinct().forEach { songId ->
                DownloadService.sendSetStopReason(
                    context,
                    ExoDownloadService::class.java,
                    songId,
                    PAUSED_STOP_REASON,
                    false,
                )
            }
        }

        override fun resume(songIds: Collection<String>) {
            songIds.distinct().forEach { songId ->
                val download = downloadUtil.downloads.value[songId] ?: return@forEach
                when (download.state) {
                    Download.STATE_FAILED -> {
                        SpotifyPlaceholders.clearUnmatched(songId)
                        DownloadService.sendAddDownload(
                            context,
                            ExoDownloadService::class.java,
                            download.request,
                            NO_STOP_REASON,
                            true,
                        )
                    }

                    Download.STATE_STOPPED ->
                        DownloadService.sendSetStopReason(
                            context,
                            ExoDownloadService::class.java,
                            songId,
                            NO_STOP_REASON,
                            true,
                        )

                    else -> Unit
                }
            }
        }

        override fun retryFailed(songIds: Collection<String>) {
            songIds.distinct().forEach { songId ->
                val download = downloadUtil.downloads.value[songId] ?: return@forEach
                if (download.state == Download.STATE_FAILED) {
                    SpotifyPlaceholders.clearUnmatched(songId)
                    DownloadService.sendAddDownload(
                        context,
                        ExoDownloadService::class.java,
                        download.request,
                        NO_STOP_REASON,
                        true,
                    )
                }
            }
        }

        override suspend fun retryFailedQobuz() = FlacDownloader.retryAllFailed(context)

        override suspend fun retryFailedQobuzTrack(songId: String) {
            FlacDownloader.retryFailed(context, setOf(songId))
        }

        override suspend fun fallbackQobuzTrackToYouTube(item: QobuzFailedItem): Boolean {
            val rawId = item.songId
            val resolvedId =
                when {
                    DownloadFallbackPolicy.isDirectYouTubeId(rawId) -> rawId
                    SpotifyPlaceholders.isPlaceholder(rawId) -> {
                        val resolved =
                            SpotifyPlaceholders.resolve(rawId, database, priority = MatchPriority.USER_BATCH, force = true)
                                ?: SpotifyPlaybackResolver.resolveToMetadata(
                                    SpotifyTrack(
                                        id = rawId,
                                        name = item.title,
                                        artists = listOf(SpotifySimpleArtist(id = null, name = item.artist)),
                                        album = item.album.takeIf(String::isNotBlank)?.let { SpotifySimpleAlbum(id = "", name = it) },
                                        durationMs = 0,
                                    ),
                                    database,
                                )
                        resolved?.id
                    }
                    else -> {
                        SpotifyPlaybackResolver.resolveToMetadata(
                            SpotifyTrack(
                                id = "",
                                name = item.title,
                                artists = listOf(SpotifySimpleArtist(id = null, name = item.artist)),
                                album = item.album.takeIf(String::isNotBlank)?.let { SpotifySimpleAlbum(id = "", name = it) },
                                durationMs = 0,
                            ),
                            database,
                        )?.id
                    }
                } ?: return false

            DownloadFallbackGuard.markFallbackToYouTube(resolvedId, context)
            val request =
                DownloadRequest
                    .Builder(resolvedId, resolvedId.toUri())
                    .setCustomCacheKey(resolvedId)
                    .setData(item.title.toByteArray())
                    .build()
            DownloadService.sendAddDownload(context, ExoDownloadService::class.java, request, false)
            FlacQueueState.dismissFailed(rawId)
            return true
        }

        override fun dismissFailedQobuzTrack(songId: String) {
            FlacQueueState.dismissFailed(songId)
        }

        override suspend fun pauseQobuzQueue() {
            FlacQueueState.pauseQueue(context)
        }

        override suspend fun resumeQobuzQueue() {
            FlacQueueState.resumeQueue(context)
        }

        override fun cancelQobuzTrack(songId: String) {
            FlacDownloader.cancelTrack(context, songId)
        }

        override suspend fun auditOfflineConsistency(): OfflineAuditReport =
            OfflineConsistencyAuditor.auditAndRepair(
                context = context,
                database = database,
                completedYoutubeIds = downloadUtil.completedIdsOnceLoaded(),
            )

        override fun remove(songIds: Collection<String>) {
            songIds.distinct().forEach { songId ->
                DownloadService.sendRemoveDownload(
                    context,
                    ExoDownloadService::class.java,
                    songId,
                    false,
                )
            }
        }

        override fun cancel(songIds: Collection<String>) {
            val known = downloadUtil.downloads.value
            val cancelled = unfinishedDownloadIds(emptyList(), songIds.mapNotNull(known::get), keepPaused = false)
            remove(cancelled)
            PlaylistDownloadCoordinator.onYouTubeTracksCancelled(context, cancelled.toSet())
        }

        override fun observeQobuzQueue(): Flow<QobuzQueueUiModel> {
            FlacQueueState.ensureLoaded(context)
            return combine(
                WorkManager
                    .getInstance(context)
                    .getWorkInfosByTagFlow(FlacDownloader.TAG)
                    .conflate(),
                FlacQueueState.pausedSpecs,
                FlacQueueState.dismissedFailedIds,
            ) { infos, pausedSpecs, dismissedIds ->
                qobuzQueueOf(infos, pausedSpecs, dismissedIds)
            }
                .distinctUntilChanged()
                .flowOn(Dispatchers.IO)
        }

        override suspend fun cancelQobuzQueue() = cancelQobuzDownloads(context)

        override suspend fun cancelAll() = downloadCanceller.cancelAll()

        override fun observeFallbackBadgeIds(): Flow<Set<String>> =
            DownloadFallbackGuard.badgeVersion
                .map { DownloadFallbackGuard.allFallbackBadgeIds(context) }
                .distinctUntilChanged()
                .flowOn(Dispatchers.IO)

        override fun observeQobuzUnavailableIds(): Flow<Set<String>> =
            WorkManager.getInstance(context).getWorkInfosByTagFlow(FlacDownloader.TAG)
                .map { infos ->
                    infos
                        .filter { info ->
                            info.state == WorkInfo.State.FAILED &&
                                info.outputData.getString(FlacDownloader.OUT_FAILURE_REASON) ==
                                FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE.name
                        }
                        .mapNotNullTo(hashSetOf()) { info -> info.outputData.getString("songId") }
                }
                .distinctUntilChanged()
                .flowOn(Dispatchers.IO)

        override fun observeNotMetRequirements(): Flow<Int> = downloadUtil.notMetRequirements

        override suspend fun upgradeFallbackToFlac(songIds: Collection<String>): Int {
            val distinctIds = songIds.distinct().filter(String::isNotBlank)
            if (distinctIds.isEmpty()) return 0
            val songs = distinctIds.chunked(500).flatMap { database.getSongsByIds(it) }
            songs.forEach { song ->
                val artistStr = song.artists.joinToString(", ") { it.name }
                DownloadFallbackGuard.clearLosslessUnavailable(song.song.id, song.song.title, artistStr, context)
                FlacDownloader.downloadFlac(
                    context = context,
                    songId = song.song.id,
                    title = song.song.title,
                    artist = artistStr,
                    album = song.album?.title ?: song.song.albumName.orEmpty(),
                    replacePending = true,
                    allowFallback = false,
                )
            }
            return songs.size
        }

        private companion object {
            const val NO_STOP_REASON = 0
            const val PAUSED_STOP_REASON = 1
        }
    }
