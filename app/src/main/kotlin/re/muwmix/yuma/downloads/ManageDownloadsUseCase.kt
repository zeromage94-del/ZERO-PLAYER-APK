package re.muwmix.yuma.downloads

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadFailureReason
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.ui.utils.orYouTubeCover
import javax.inject.Inject
import kotlin.math.roundToInt

enum class DownloadMediaType {
    PLAYLIST,
    ALBUM,
    SONG,
}

@Immutable
data class DownloadEntryUiModel(
    val id: String,
    val title: String,
    val supportingText: String?,
    val thumbnailUrl: String?,
    val destinationRoute: String?,
    val playbackMetadata: MediaMetadata?,
    val durationSeconds: Int?,
    val songIds: List<String>,
    val totalCount: Int,
    val modifiedAtMs: Long,
    val progress: Float,
    val percent: Int,
    val speedBytesPerSecond: Long,
    val paused: Boolean,
    val failed: Boolean,
    val downloadState: Int? = null,
    val failureReason: DownloadFailureReason? = null,
    val children: List<DownloadEntryUiModel> = emptyList(),
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val isCollection: Boolean = songIds.size > 1,
    /** Bytes on the device of the songs that finished. */
    val sizeBytes: Long = 0L,
)

internal data class AggregateDownloadStatus(
    val isCollection: Boolean,
    val completedCount: Int,
    val failedCount: Int,
    val hasActiveWork: Boolean,
    val failed: Boolean,
    val paused: Boolean,
)

internal fun computeAggregateDownloadStatus(states: List<Int>): AggregateDownloadStatus {
    val isCollection = states.size > 1
    val completedCount = states.count { it == Download.STATE_COMPLETED }
    val activeStates =
        states.filter {
            it == Download.STATE_QUEUED ||
                it == Download.STATE_DOWNLOADING ||
                it == Download.STATE_RESTARTING ||
                it == Download.STATE_STOPPED ||
                it == Download.STATE_FAILED
        }
    val failedCount = activeStates.count { it == Download.STATE_FAILED }
    val hasActiveWork =
        activeStates.any {
            it == Download.STATE_QUEUED ||
                it == Download.STATE_DOWNLOADING ||
                it == Download.STATE_RESTARTING
        }
    val failed =
        if (isCollection) {
            failedCount > 0 && !hasActiveWork
        } else {
            activeStates.any { it == Download.STATE_FAILED }
        }
    val paused =
        activeStates.isNotEmpty() &&
            activeStates.all { it == Download.STATE_STOPPED || it == Download.STATE_FAILED }
    return AggregateDownloadStatus(
        isCollection = isCollection,
        completedCount = completedCount,
        failedCount = failedCount,
        hasActiveWork = hasActiveWork,
        failed = failed,
        paused = paused,
    )
}

@Immutable
data class DownloadSectionUiModel(
    val mediaType: DownloadMediaType,
    val entries: List<DownloadEntryUiModel>,
) {
    val songIds: List<String> = entries.flatMap(DownloadEntryUiModel::songIds).distinct()
    val paused: Boolean = entries.isNotEmpty() && entries.all(DownloadEntryUiModel::paused)
    val percent: Int =
        entries
            .map(DownloadEntryUiModel::progress)
            .average()
            .times(100)
            .roundToInt()
            .coerceIn(0, 100)
    val speedBytesPerSecond: Long = entries.sumOf(DownloadEntryUiModel::speedBytesPerSecond)
}

@Immutable
data class DownloadLibraryUiModel(
    val downloadedSections: List<DownloadSectionUiModel>,
    val progressSections: List<DownloadSectionUiModel>,
    val batchItems: List<DownloadBatchItem> = emptyList(),
) {
    val isEmpty: Boolean = downloadedSections.isEmpty() && progressSections.isEmpty()
}

class ManageDownloadsUseCase
    @Inject
    constructor(
        private val repository: DownloadRepository,
    ) {
        private val byteSamples = mutableMapOf<String, ByteSample>()

        fun observe(): Flow<DownloadLibraryUiModel> = repository.observeDownloads().map(::mapSnapshot).flowOn(Dispatchers.Default)

        fun pause(songIds: Collection<String>) = repository.pause(songIds)

        fun resume(songIds: Collection<String>) = repository.resume(songIds)

        fun retryFailed(songIds: Collection<String>) = repository.retryFailed(songIds)

        suspend fun retryFailedQobuz() = repository.retryFailedQobuz()

        suspend fun retryFailedQobuzTrack(songId: String) = repository.retryFailedQobuzTrack(songId)

        suspend fun fallbackQobuzTrackToYouTube(item: QobuzFailedItem): Boolean = repository.fallbackQobuzTrackToYouTube(item)

        fun dismissFailedQobuzTrack(songId: String) = repository.dismissFailedQobuzTrack(songId)

        suspend fun pauseQobuzQueue() = repository.pauseQobuzQueue()

        suspend fun resumeQobuzQueue() = repository.resumeQobuzQueue()

        fun cancelQobuzTrack(songId: String) = repository.cancelQobuzTrack(songId)

        suspend fun auditOfflineConsistency() = repository.auditOfflineConsistency()

        fun remove(songIds: Collection<String>) = repository.remove(songIds)

        fun cancel(songIds: Collection<String>) = repository.cancel(songIds)

        fun observeQobuzQueue(): Flow<QobuzQueueUiModel> = repository.observeQobuzQueue()

        suspend fun cancelQobuzQueue() = repository.cancelQobuzQueue()

        suspend fun cancelAll() = repository.cancelAll()

        fun observeFallbackBadgeIds(): Flow<Set<String>> = repository.observeFallbackBadgeIds()

        fun observeNotMetRequirements(): Flow<Int> = repository.observeNotMetRequirements()

        fun observeQobuzUnavailableIds(): Flow<Set<String>> = repository.observeQobuzUnavailableIds()

        suspend fun upgradeFallbackToFlac(songIds: Collection<String>): Int = repository.upgradeFallbackToFlac(songIds)

        private fun mapSnapshot(snapshot: DownloadRepositorySnapshot): DownloadLibraryUiModel {
            val now = SystemClock.elapsedRealtime()
            val speeds = calculateSpeeds(snapshot.downloads, now)
            val songsById = snapshot.songs.associateBy { it.song.id }
            val completedIds =
                snapshot.downloads.values
                    .filter { it.state == Download.STATE_COMPLETED }
                    .mapTo(mutableSetOf()) { it.request.id }
            val activeIds =
                snapshot.downloads.values
                    .filter { it.isVisibleInProgress() }
                    .mapTo(mutableSetOf()) { it.request.id }

            val albumSongIds =
                snapshot.songs
                    .mapNotNull { song ->
                        val albumId = song.album?.id ?: song.song.albumId
                        albumId?.let { it to song.song.id }
                    }.groupBy({ it.first }, { it.second })
            val playlistSongIds =
                snapshot.playlistSongMaps
                    .groupBy({ it.playlistId }, { it.songId })

            val downloadedSections =
                buildList {
                    buildPlaylistEntries(
                        snapshot = snapshot,
                        groupSongIds = playlistSongIds,
                        relevantIds = completedIds,
                        downloads = snapshot.downloads,
                        failureReasons = snapshot.failureReasons,
                        speeds = speeds,
                        requireCompleted = true,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.PLAYLIST, it))
                    }
                    buildAlbumEntries(
                        snapshot = snapshot,
                        groupSongIds = albumSongIds,
                        relevantIds = completedIds,
                        downloads = snapshot.downloads,
                        failureReasons = snapshot.failureReasons,
                        speeds = speeds,
                        requireCompleted = true,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.ALBUM, it))
                    }
                    buildSongEntries(
                        songIds = completedIds,
                        songsById = songsById,
                        downloads = snapshot.downloads,
                        failureReasons = snapshot.failureReasons,
                        speeds = speeds,
                        sortByStartTime = false,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.SONG, it))
                    }
                }

            val progressSections =
                buildList {
                    buildPlaylistEntries(
                        snapshot = snapshot,
                        groupSongIds = playlistSongIds,
                        relevantIds = activeIds,
                        downloads = snapshot.downloads,
                        failureReasons = snapshot.failureReasons,
                        speeds = speeds,
                        requireCompleted = false,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.PLAYLIST, it))
                    }
                    buildAlbumEntries(
                        snapshot = snapshot,
                        groupSongIds = albumSongIds,
                        relevantIds = activeIds,
                        downloads = snapshot.downloads,
                        failureReasons = snapshot.failureReasons,
                        speeds = speeds,
                        requireCompleted = false,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.ALBUM, it))
                    }
                    buildSongEntries(
                        songIds = activeIds,
                        songsById = songsById,
                        downloads = snapshot.downloads,
                        failureReasons = snapshot.failureReasons,
                        speeds = speeds,
                        sortByStartTime = true,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.SONG, it))
                    }
                }

            return DownloadLibraryUiModel(
                downloadedSections = downloadedSections,
                progressSections = progressSections,
                batchItems = snapshot.downloads.values.mapNotNull { it.toBatchItem() },
            )
        }

        private fun Download.toBatchItem(): DownloadBatchItem? {
            if (!state.isTrackedState()) return null
            val finished = state == Download.STATE_COMPLETED || state == Download.STATE_FAILED
            return DownloadBatchItem(
                queuedAtMs = startTimeMs,
                finishedAtMs = updateTimeMs.takeIf { finished },
                failed = state == Download.STATE_FAILED,
                progress = percentDownloaded.takeIf { it >= 0f }?.div(100f) ?: 0f,
            )
        }

        private fun buildPlaylistEntries(
            snapshot: DownloadRepositorySnapshot,
            groupSongIds: Map<String, List<String>>,
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            failureReasons: Map<String, DownloadFailureReason>,
            speeds: Map<String, Long>,
            requireCompleted: Boolean,
            songsById: Map<String, Song>,
        ): List<DownloadEntryUiModel> =
            snapshot.playlists
                .mapNotNull { playlist ->
                    val songIds = groupSongIds[playlist.id].orEmpty().distinct()
                    if (!songIds.isCollectionMatch(relevantIds, downloads, requireCompleted)) return@mapNotNull null
                    val completedSongIds = songIds.filter { it in relevantIds }
                    val children = if (requireCompleted) {
                        completedSongIds.mapNotNull { songId ->
                            val song = songsById[songId]
                            val download = downloads[songId] ?: return@mapNotNull null
                            buildEntry(
                                id = "song:$songId",
                                title = song?.song?.title ?: download.requestTitle(),
                                supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                                thumbnailUrl = song?.song?.thumbnailUrl.orYouTubeCover(songId),
                                destinationRoute = null,
                                playbackMetadata = song?.toMediaMetadata() ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                    thumbnailUrl = null.orYouTubeCover(songId),
                                ),
                                durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                                songIds = listOf(songId),
                                downloads = downloads,
                                failureReasons = failureReasons,
                                speeds = speeds,
                            )
                        }
                    } else {
                        emptyList()
                    }
                    buildEntry(
                        id = "playlist:${playlist.id}",
                        title = playlist.title,
                        supportingText = null,
                        thumbnailUrl = playlist.thumbnails.firstOrNull(),
                        destinationRoute =
                            playlist.playlist.browseId?.let { "online_playlist/$it" }
                                ?: "local_playlist/${playlist.id}",
                        playbackMetadata = null,
                        durationSeconds = null,
                        songIds = if (requireCompleted) completedSongIds else songIds,
                        downloads = downloads,
                        failureReasons = failureReasons,
                        speeds = speeds,
                        children = children,
                        sortByStartTime = !requireCompleted,
                    )
                }.sortedByDescending { entry -> entry.modifiedAtMs }

        private fun buildAlbumEntries(
            snapshot: DownloadRepositorySnapshot,
            groupSongIds: Map<String, List<String>>,
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            failureReasons: Map<String, DownloadFailureReason>,
            speeds: Map<String, Long>,
            requireCompleted: Boolean,
            songsById: Map<String, Song>,
        ): List<DownloadEntryUiModel> =
            snapshot.albums
                .mapNotNull { album ->
                    val songIds = groupSongIds[album.id].orEmpty().distinct()
                    if (!songIds.isCollectionMatch(relevantIds, downloads, requireCompleted)) return@mapNotNull null
                    val completedSongIds = songIds.filter { it in relevantIds }
                    val children = if (requireCompleted) {
                        completedSongIds.mapNotNull { songId ->
                            val song = songsById[songId]
                            val download = downloads[songId] ?: return@mapNotNull null
                            buildEntry(
                                id = "song:$songId",
                                title = song?.song?.title ?: download.requestTitle(),
                                supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                                thumbnailUrl = song?.song?.thumbnailUrl.orYouTubeCover(songId),
                                destinationRoute = null,
                                playbackMetadata = song?.toMediaMetadata() ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                    thumbnailUrl = null.orYouTubeCover(songId),
                                ),
                                durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                                songIds = listOf(songId),
                                downloads = downloads,
                                failureReasons = failureReasons,
                                speeds = speeds,
                            )
                        }
                    } else {
                        emptyList()
                    }
                    buildEntry(
                        id = "album:${album.id}",
                        title = album.title,
                        supportingText = album.artists.joinToString { it.name }.ifBlank { null },
                        thumbnailUrl = album.thumbnailUrl,
                        destinationRoute = "album/${album.id}",
                        playbackMetadata = null,
                        durationSeconds = null,
                        songIds = if (requireCompleted) completedSongIds else songIds,
                        downloads = downloads,
                        failureReasons = failureReasons,
                        speeds = speeds,
                        children = children,
                        sortByStartTime = !requireCompleted,
                    )
                }.sortedByDescending { entry -> entry.modifiedAtMs }

        private fun buildSongEntries(
            songIds: Set<String>,
            songsById: Map<String, Song>,
            downloads: Map<String, Download>,
            failureReasons: Map<String, DownloadFailureReason>,
            speeds: Map<String, Long>,
            sortByStartTime: Boolean = false,
        ): List<DownloadEntryUiModel> =
            songIds
                .mapNotNull { songId ->
                    val download = downloads[songId] ?: return@mapNotNull null
                    val song = songsById[songId]
                    buildEntry(
                        id = "song:$songId",
                        title = song?.song?.title ?: download.requestTitle(),
                        supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                        thumbnailUrl = song?.song?.thumbnailUrl.orYouTubeCover(songId),
                        destinationRoute = null,
                        playbackMetadata =
                            song?.toMediaMetadata()
                                ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                    thumbnailUrl = null.orYouTubeCover(songId),
                                ),
                        durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                        songIds = listOf(songId),
                        downloads = downloads,
                        failureReasons = failureReasons,
                        speeds = speeds,
                        sortByStartTime = sortByStartTime,
                    )
                }.sortedByDescending { it.modifiedAtMs }

        private fun buildEntry(
            id: String,
            title: String,
            supportingText: String?,
            thumbnailUrl: String?,
            destinationRoute: String?,
            playbackMetadata: MediaMetadata?,
            durationSeconds: Int?,
            songIds: List<String>,
            downloads: Map<String, Download>,
            failureReasons: Map<String, DownloadFailureReason>,
            speeds: Map<String, Long>,
            children: List<DownloadEntryUiModel> = emptyList(),
            sortByStartTime: Boolean = false,
        ): DownloadEntryUiModel {
            val entries = songIds.mapNotNull(downloads::get)
            val activeEntries = entries.filter { it.isVisibleInProgress() }
            val singleDownload = songIds.singleOrNull()?.let(downloads::get)
            val status = computeAggregateDownloadStatus(entries.map(Download::state))
            val failureReason =
                if (singleDownload != null) {
                    if (singleDownload.state == Download.STATE_FAILED) {
                        failureReasons[singleDownload.request.id]
                    } else {
                        null
                    }
                } else if (status.failed) {
                    activeEntries
                        .filter { it.state == Download.STATE_FAILED }
                        .firstNotNullOfOrNull { failureReasons[it.request.id] }
                } else {
                    null
                }
            val progress =
                songIds
                    .map { songId ->
                        when (val download = downloads[songId]) {
                            null -> {
                                0f
                            }

                            else -> {
                                if (download.state == Download.STATE_COMPLETED) {
                                    1f
                                } else {
                                    download.percentDownloaded.takeIf { it >= 0f }?.div(100f) ?: 0f
                                }
                            }
                        }
                    }.average()
                    .toFloat()
                    .coerceIn(0f, 1f)
            return DownloadEntryUiModel(
                id = id,
                title = title,
                supportingText = supportingText,
                thumbnailUrl = thumbnailUrl,
                destinationRoute = destinationRoute,
                playbackMetadata = playbackMetadata,
                durationSeconds = durationSeconds,
                songIds = songIds,
                totalCount = songIds.size,
                modifiedAtMs =
                    if (sortByStartTime) {
                        entries.maxOfOrNull(Download::startTimeMs) ?: 0L
                    } else {
                        entries.maxOfOrNull(Download::updateTimeMs) ?: 0L
                    },
                progress = progress,
                percent = (progress * 100f).roundToInt().coerceIn(0, 100),
                speedBytesPerSecond = activeEntries.sumOf { speeds[it.request.id] ?: 0L },
                paused = status.paused,
                failed = status.failed,
                downloadState = singleDownload?.state,
                failureReason = failureReason,
                children = children,
                completedCount = status.completedCount,
                failedCount = status.failedCount,
                isCollection = status.isCollection,
                sizeBytes = entries.filter { it.state == Download.STATE_COMPLETED }.sumOf { it.bytesDownloaded },
            )
        }

        private fun calculateSpeeds(
            downloads: Map<String, Download>,
            now: Long,
        ): Map<String, Long> {
            byteSamples.keys.retainAll(downloads.keys)
            return downloads.mapValues { (songId, download) ->
                val previous = byteSamples[songId]
                val currentBytes = download.bytesDownloaded.coerceAtLeast(0L)
                if (download.state != Download.STATE_DOWNLOADING || previous == null || currentBytes < previous.bytes) {
                    byteSamples[songId] = ByteSample(currentBytes, now, 0L)
                    return@mapValues 0L
                }

                if (currentBytes == previous.bytes) {
                    return@mapValues if (now - previous.timestampMs <= SPEED_SAMPLE_HOLD_MS) {
                        previous.speedBytesPerSecond
                    } else {
                        0L
                    }
                }

                val elapsedMs = (now - previous.timestampMs).coerceAtLeast(1L)
                val downloadedBytes = currentBytes - previous.bytes
                val speed = downloadedBytes * 1_000L / elapsedMs
                byteSamples[songId] = ByteSample(currentBytes, now, speed)
                speed
            }
        }

        private fun List<String>.isCollectionMatch(
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            requireCompleted: Boolean,
        ): Boolean {
            if (size < MIN_COLLECTION_SIZE || none(relevantIds::contains)) return false
            return if (requireCompleted) {
                any { downloads[it]?.state == Download.STATE_COMPLETED }
            } else {
                all { downloads[it]?.state?.isTrackedState() == true }
            }
        }

        private fun Download.requestTitle(): String = request.data.toString(Charsets.UTF_8).ifBlank { request.id }

        private fun Download.isVisibleInProgress(): Boolean = state.isProgressState()

        private fun Int.isTrackedState(): Boolean = this == Download.STATE_COMPLETED || isProgressState()

        private fun Int.isProgressState(): Boolean =
            this == Download.STATE_QUEUED ||
                this == Download.STATE_DOWNLOADING ||
                this == Download.STATE_RESTARTING ||
                this == Download.STATE_STOPPED ||
                this == Download.STATE_FAILED

        private fun Int.isPausedState(): Boolean = this == Download.STATE_STOPPED || this == Download.STATE_FAILED

        private data class ByteSample(
            val bytes: Long,
            val timestampMs: Long,
            val speedBytesPerSecond: Long,
        )

        private companion object {
            const val MIN_COLLECTION_SIZE = 2
            const val SPEED_SAMPLE_HOLD_MS = 2_500L
        }
    }
