package re.muwmix.yuma.download

import java.util.Locale
import kotlin.math.roundToLong

/** Estado consolidado de download/disponibilidade offline de uma playlist. */
enum class PlaylistOfflineStatus {
    NOT_DOWNLOADED,
    PROCESSING,
    QUEUED,
    DOWNLOADING,
    PARTIAL,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class TrackTransferState {
    QUEUED,
    DOWNLOADING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

data class TrackDownloadSnapshot(
    val songId: String,
    val title: String,
    val state: TrackTransferState,
    val bytesDownloaded: Long = 0L,
    val bytesTotal: Long = -1L,
    val speedBytesPerSec: Long = 0L,
)

data class PlaylistDownloadSnapshot(
    val status: PlaylistOfflineStatus,
    val format: PlaylistDownloadFormat,
    val total: Int,
    val identifying: Int,
    val alreadyDownloaded: Int,
    val completedInSession: Int,
    val downloading: Int,
    val queued: Int,
    val failed: Int,
    val notFound: Int,
    val cancelled: Int,
    val progressFraction: Float,
    val speedBytesPerSec: Long,
    val averageSpeedBytesPerSec: Long,
    val bytesTransferred: Long,
    val estimatedTotalBytes: Long,
    val estimatedRemainingSeconds: Long?,
    val activeTracks: List<TrackDownloadSnapshot>,
    val failedTracks: List<TrackDownloadSnapshot>,
    val failedSongIds: List<String>,
    val canCancel: Boolean,
    val canRetry: Boolean,
    val canDismiss: Boolean,
) {
    val totalCompleted: Int get() = alreadyDownloaded + completedInSession
    val totalErrors: Int get() = failed + notFound
}

/**
 * Cálculo puro (testável em JVM sem Android) do estado, progresso, velocidade e ETA de um pedido
 * de "Baixar playlist completa".
 */
object PlaylistDownloadProgressCalculator {
    fun compute(
        job: PlaylistDownloadJob,
        trackStates: Map<String, TrackDownloadSnapshot>,
        nowElapsedMs: Long = job.startedAtMs,
    ): PlaylistDownloadSnapshot {
        val total = job.total.coerceAtLeast(0)
        val identifying = if (job.phase == PlaylistDownloadPhase.IDENTIFYING) {
            (total - job.processed).coerceAtLeast(0)
        } else {
            0
        }

        var completedInSession = 0
        var downloading = 0
        var queued = 0
        var failed = 0
        var cancelled = 0
        var speedBytesPerSec = 0L
        var bytesTransferred = 0L
        var completedWithSizeCount = 0
        var completedWithSizeBytes = 0L
        var activePartialFraction = 0.0
        var activeRemainingBytes = 0L
        val activeTracks = ArrayList<TrackDownloadSnapshot>()
        val failedTracks = ArrayList<TrackDownloadSnapshot>()
        val failedSongIds = ArrayList<String>()

        for (songId in job.trackedIds) {
            val snap = trackStates[songId] ?: TrackDownloadSnapshot(
                songId = songId,
                title = job.trackedMeta[songId]?.title.orEmpty(),
                state = if (job.phase == PlaylistDownloadPhase.CANCELLED) {
                    TrackTransferState.CANCELLED
                } else {
                    TrackTransferState.QUEUED
                },
            )
            when (snap.state) {
                TrackTransferState.SUCCEEDED -> {
                    completedInSession++
                    if (snap.bytesDownloaded > 0L) {
                        bytesTransferred += snap.bytesDownloaded
                        completedWithSizeCount++
                        completedWithSizeBytes += snap.bytesDownloaded
                    }
                }
                TrackTransferState.DOWNLOADING -> {
                    downloading++
                    if (snap.bytesDownloaded > 0L) bytesTransferred += snap.bytesDownloaded
                    if (snap.speedBytesPerSec > 0L) speedBytesPerSec += snap.speedBytesPerSec
                    if (snap.bytesTotal > 0L) {
                        activePartialFraction += (snap.bytesDownloaded.toDouble() / snap.bytesTotal).coerceIn(0.0, 1.0)
                        activeRemainingBytes += (snap.bytesTotal - snap.bytesDownloaded).coerceAtLeast(0L)
                    }
                    activeTracks.add(snap)
                }
                TrackTransferState.QUEUED -> {
                    queued++
                    activeTracks.add(snap)
                }
                TrackTransferState.FAILED -> {
                    failed++
                    failedTracks.add(snap)
                    failedSongIds.add(songId)
                }
                TrackTransferState.CANCELLED -> {
                    cancelled++
                }
            }
        }

        val totalCompleted = job.alreadyDownloaded + completedInSession
        val totalErrors = failed + job.notFound
        val isIdentifying = job.phase == PlaylistDownloadPhase.IDENTIFYING
        val hasActiveWork = isIdentifying || downloading > 0 || queued > 0

        val status = when {
            downloading > 0 -> PlaylistOfflineStatus.DOWNLOADING
            isIdentifying -> PlaylistOfflineStatus.PROCESSING
            queued > 0 -> PlaylistOfflineStatus.QUEUED
            job.phase == PlaylistDownloadPhase.CANCELLED && totalCompleted == 0 -> PlaylistOfflineStatus.CANCELLED
            job.phase == PlaylistDownloadPhase.FAILED && totalCompleted == 0 -> PlaylistOfflineStatus.FAILED
            total > 0 && totalCompleted >= total && totalErrors == 0 -> PlaylistOfflineStatus.COMPLETED
            totalErrors > 0 && totalCompleted == 0 -> PlaylistOfflineStatus.FAILED
            totalErrors > 0 && totalCompleted > 0 -> PlaylistOfflineStatus.PARTIAL
            totalCompleted in 1 until total -> PlaylistOfflineStatus.PARTIAL
            else -> PlaylistOfflineStatus.NOT_DOWNLOADED
        }

        val progressFraction = if (total <= 0) {
            0f
        } else {
            ((totalCompleted + activePartialFraction) / total.toDouble()).toFloat().coerceIn(0f, 1f)
        }

        val avgTrackBytes = when {
            completedWithSizeCount > 0 -> completedWithSizeBytes / completedWithSizeCount
            job.format == PlaylistDownloadFormat.MP3_320 -> ESTIMATED_MP3_BYTES_PER_TRACK
            job.format == PlaylistDownloadFormat.YOUTUBE -> ESTIMATED_YOUTUBE_BYTES_PER_TRACK
            else -> ESTIMATED_FLAC_BYTES_PER_TRACK
        }
        val tracksToTransfer = (total - job.alreadyDownloaded).coerceAtLeast(0)
        val estimatedTotalBytes = maxOf(bytesTransferred, tracksToTransfer.toLong() * avgTrackBytes)

        val elapsedSec = ((nowElapsedMs - job.startedAtMs).coerceAtLeast(0L)) / 1000.0
        val averageSpeedBytesPerSec = if (!job.restored && elapsedSec >= 1.0 && bytesTransferred > 0L) {
            (bytesTransferred / elapsedSec).roundToLong()
        } else {
            speedBytesPerSec
        }

        // ETA estimado quando há velocidade real medida
        val effectiveSpeed = if (speedBytesPerSec > 0L) speedBytesPerSec else averageSpeedBytesPerSec
        val estimatedRemainingSeconds: Long? = if (effectiveSpeed > 0L && (downloading > 0 || queued > 0)) {
            val queuedRemainingBytes = (queued + identifying).toLong() * avgTrackBytes
            val totalRemainingBytes = activeRemainingBytes + queuedRemainingBytes
            if (totalRemainingBytes > 0L) (totalRemainingBytes.toDouble() / effectiveSpeed).roundToLong().coerceAtLeast(1L) else null
        } else {
            null
        }

        return PlaylistDownloadSnapshot(
            status = status,
            format = job.format,
            total = total,
            identifying = identifying,
            alreadyDownloaded = job.alreadyDownloaded,
            completedInSession = completedInSession,
            downloading = downloading,
            queued = queued,
            failed = failed,
            notFound = job.notFound,
            cancelled = cancelled,
            progressFraction = progressFraction,
            speedBytesPerSec = speedBytesPerSec,
            averageSpeedBytesPerSec = averageSpeedBytesPerSec,
            bytesTransferred = bytesTransferred,
            estimatedTotalBytes = estimatedTotalBytes,
            estimatedRemainingSeconds = estimatedRemainingSeconds,
            activeTracks = activeTracks,
            failedTracks = failedTracks,
            failedSongIds = failedSongIds,
            canCancel = hasActiveWork,
            canRetry = failedSongIds.isNotEmpty() && !isIdentifying,
            canDismiss = !hasActiveWork,
        )
    }

    /** Os tamanhos por faixa abaixo valem para uma música desta duração. */
    const val TYPICAL_TRACK_SECONDS = 240L

    const val ESTIMATED_FLAC_BYTES_PER_TRACK = 32_000_000L
    const val ESTIMATED_FLAC_HIRES_BYTES_PER_TRACK = 85_000_000L
    const val ESTIMATED_FLAC_MAX_BYTES_PER_TRACK = 95_000_000L
    const val ESTIMATED_MP3_BYTES_PER_TRACK = 9_000_000L
    const val ESTIMATED_YOUTUBE_BYTES_PER_TRACK = 4_000_000L

    /**
     * [totalSeconds] é a duração somada das faixas. [flacBytesPerSecond] vem dos FLACs que a pessoa já tem
     * ([averageFlacBytesPerSecond]); sem ele valem os tamanhos por faixa da qualidade pedida.
     */
    fun estimatePlaylistBytes(
        trackCount: Int,
        format: PlaylistDownloadFormat,
        flacQuality: re.muwmix.yuma.constants.FlacQuality = re.muwmix.yuma.constants.FlacQuality.CD,
        totalSeconds: Long = trackCount.coerceAtLeast(0) * TYPICAL_TRACK_SECONDS,
        flacBytesPerSecond: Long? = null,
    ): Long {
        if (format == PlaylistDownloadFormat.FLAC && flacBytesPerSecond != null) return totalSeconds * flacBytesPerSecond
        val perTrack = when (format) {
            PlaylistDownloadFormat.FLAC -> when (flacQuality) {
                re.muwmix.yuma.constants.FlacQuality.CD -> ESTIMATED_FLAC_BYTES_PER_TRACK
                re.muwmix.yuma.constants.FlacQuality.HI_RES -> ESTIMATED_FLAC_HIRES_BYTES_PER_TRACK
                re.muwmix.yuma.constants.FlacQuality.MAX -> ESTIMATED_FLAC_MAX_BYTES_PER_TRACK
            }
            PlaylistDownloadFormat.MP3_320 -> ESTIMATED_MP3_BYTES_PER_TRACK
            PlaylistDownloadFormat.YOUTUBE -> ESTIMATED_YOUTUBE_BYTES_PER_TRACK
        }
        return totalSeconds * perTrack / TYPICAL_TRACK_SECONDS
    }

    /** Soma das durações; faixa sem duração conhecida conta como uma de [TYPICAL_TRACK_SECONDS]. */
    fun totalSeconds(durations: Iterable<Int>): Long = durations.sumOf { if (it > 0) it.toLong() else TYPICAL_TRACK_SECONDS }

    fun resolveOfflineStatus(
        totalTracks: Int,
        offlineCount: Int,
        snapshot: PlaylistDownloadSnapshot?,
    ): PlaylistOfflineStatus {
        if (snapshot != null) return snapshot.status
        return when {
            totalTracks <= 0 || offlineCount <= 0 -> PlaylistOfflineStatus.NOT_DOWNLOADED
            offlineCount >= totalTracks -> PlaylistOfflineStatus.COMPLETED
            else -> PlaylistOfflineStatus.PARTIAL
        }
    }

    fun formatSpeed(bytesPerSec: Long): String = when {
        bytesPerSec <= 0L -> "0 KB/s"
        bytesPerSec >= 1_048_576L -> String.format(Locale.getDefault(), "%.1f MB/s", bytesPerSec / 1_048_576.0)
        else -> String.format(Locale.getDefault(), "%.0f KB/s", bytesPerSec / 1_024.0)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "0 MB"
        bytes >= 1_073_741_824L -> String.format(Locale.getDefault(), "%.2f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1_048_576.0)
        else -> String.format(Locale.getDefault(), "%.0f KB", bytes / 1_024.0)
    }

    fun formatEta(seconds: Long?): String? {
        if (seconds == null || seconds <= 0L) return null
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> String.format(Locale.getDefault(), "~%dh %02dm", h, m)
            m > 0 -> String.format(Locale.getDefault(), "~%dm %02ds", m, s)
            else -> String.format(Locale.getDefault(), "~%ds", s)
        }
    }
}
