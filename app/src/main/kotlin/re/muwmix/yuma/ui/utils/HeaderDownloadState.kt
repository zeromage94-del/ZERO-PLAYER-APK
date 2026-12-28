/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.utils

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.playback.ExoDownloadService

@Immutable
sealed interface HeaderDownloadState {
    data object None : HeaderDownloadState

    data object Completed : HeaderDownloadState

    @Immutable
    data class Partial(
        val progress: Float,
    ) : HeaderDownloadState
}

/**
 * Downloads e estado do cabeçalho de uma lista, calculados fora da main thread. O mapa é o mesmo enquanto nenhum
 * download muda de estado: um avanço de percentual só redesenha o cabeçalho.
 */
fun DownloadUtil.observeHeaderDownload(songIds: List<String>): Flow<Pair<Map<String, Download>, HeaderDownloadState>> =
    combine(downloads, downloadProgress) { states, progress -> states to headerDownloadState(songIds, states, progress) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

fun headerDownloadState(
    songIds: List<String>,
    downloads: Map<String, Download>,
    progressPercent: Map<String, Float> = emptyMap(),
): HeaderDownloadState {
    if (songIds.isEmpty()) return HeaderDownloadState.None

    var completedCount = 0
    var progressTotal = 0f
    var hasAnyDownload = false

    val distinctSongIds = songIds.distinct()

    distinctSongIds.forEach { songId ->
        val download = downloads[songId]
        when (download?.state) {
            Download.STATE_COMPLETED -> {
                completedCount++
                progressTotal += 1f
                hasAnyDownload = true
            }

            Download.STATE_QUEUED,
            Download.STATE_DOWNLOADING,
            Download.STATE_RESTARTING,
            -> {
                val progress =
                    (progressPercent[songId] ?: download.percentDownloaded)
                        .takeIf { it >= 0f }
                        ?.div(100f)
                        ?: 0f
                progressTotal += progress.coerceIn(0f, 1f)
                hasAnyDownload = true
            }

            Download.STATE_STOPPED -> {
                if (download.stopReason != DOWNLOAD_STOP_REASON_NONE) {
                    val progress =
                        download.percentDownloaded
                            .takeIf { it >= 0f }
                            ?.div(100f)
                            ?: 0f
                    progressTotal += progress.coerceIn(0f, 1f)
                    hasAnyDownload = true
                }
            }

            else -> Unit
        }
    }

    val distinctCount = distinctSongIds.size
    return when {
        completedCount == distinctCount -> {
            HeaderDownloadState.Completed
        }

        hasAnyDownload -> {
            HeaderDownloadState.Partial(
                progress = (progressTotal / distinctCount).coerceIn(0f, 1f),
            )
        }

        else -> {
            HeaderDownloadState.None
        }
    }
}

private val downloadDispatchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

fun sendRemoveDownloads(
    context: Context,
    songIds: List<String>,
) {
    val idsToRemove = songIds.distinct()
    if (idsToRemove.isEmpty()) return

    val appContext = context.applicationContext
    downloadDispatchScope.launch {
        idsToRemove.chunked(30).forEachIndexed { index, batch ->
            if (index > 0) {
                delay(20L)
            }
            batch.forEach { songId ->
                DownloadService.sendRemoveDownload(
                    appContext,
                    ExoDownloadService::class.java,
                    songId,
                    false,
                )
            }
        }
    }
}

fun activeDownloadIds(
    songIds: List<String>,
    downloads: Map<String, Download>,
): List<String> =
    songIds.distinct().filter { songId ->
        when (downloads[songId]?.state) {
            Download.STATE_QUEUED,
            Download.STATE_DOWNLOADING,
            Download.STATE_RESTARTING,
            -> true

            Download.STATE_STOPPED -> downloads[songId]?.stopReason != DOWNLOAD_STOP_REASON_NONE

            else -> false
        }
    }

private const val DOWNLOAD_STOP_REASON_NONE = 0
