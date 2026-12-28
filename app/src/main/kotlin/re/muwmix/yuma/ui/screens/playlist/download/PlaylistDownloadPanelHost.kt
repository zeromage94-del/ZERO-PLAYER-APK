package re.muwmix.yuma.ui.screens.playlist.download

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadPhase
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.PlaylistDownloadSnapshot
import re.muwmix.yuma.download.TrackDownloadSnapshot
import re.muwmix.yuma.download.TrackTransferState
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownloadPanel

/**
 * Painel de progresso de "baixar playlist/álbum", igual para Spotify e YouTube Music.
 *
 * Isola a coleta do progresso de downloads (WorkManager / DownloadManager) dentro de um composable
 * dedicado: enquanto os downloads atualizam, apenas este card recompõe — nunca a lista da tela.
 * Faixas Qobuz "concluídas" cujo arquivo sumiu do disco aparecem como falha (dá para tentar de novo)
 * em vez de contar como baixadas.
 */
@Composable
fun PlaylistDownloadPanelHost(
    playlistId: String,
    downloadUtil: DownloadUtil,
    onResume: ((PlaylistDownloadFormat) -> Unit)?,
    modifier: Modifier = Modifier,
    /** O que o painel mostra, para quem também o mostra fora dele. Nulo quando não há pedido. */
    onSnapshotChange: (PlaylistDownloadSnapshot?) -> Unit = {},
) {
    val context = LocalContext.current
    // Verificação de arquivo uma vez por faixa concluída (não a cada atualização de progresso).
    val fileCheck = remember(playlistId) { ConcurrentHashMap<String, Boolean>() }
    val downloadSnapshot by remember(context, playlistId, downloadUtil) {
        val workFlow = WorkManager.getInstance(context)
            .getWorkInfosByTagFlow(FlacDownloader.TAG)
            .conflate()
        combine(
            PlaylistDownloadCoordinator.jobs.map { it[playlistId] }.distinctUntilChanged(),
            workFlow,
            downloadUtil.downloadsWithProgress,
        ) { job, qobuzWorkInfos, youtubeDownloads ->
            if (job == null) return@combine null
            val qobuzById = SpotifyPlaylistDownload.qobuzStates(qobuzWorkInfos)

            fun youtubeSnapshot(songId: String, title: String, dl: Download?): TrackDownloadSnapshot {
                val transferState = when (dl?.state) {
                    Download.STATE_COMPLETED -> TrackTransferState.SUCCEEDED
                    Download.STATE_DOWNLOADING -> TrackTransferState.DOWNLOADING
                    Download.STATE_FAILED -> TrackTransferState.FAILED
                    Download.STATE_REMOVING -> TrackTransferState.CANCELLED
                    else -> if (job.phase == PlaylistDownloadPhase.CANCELLED) TrackTransferState.CANCELLED else TrackTransferState.QUEUED
                }
                return TrackDownloadSnapshot(
                    songId = songId,
                    title = title,
                    state = transferState,
                    bytesDownloaded = dl?.bytesDownloaded ?: 0L,
                    bytesTotal = dl?.contentLength ?: -1L,
                )
            }

            suspend fun qobuzSnapshot(id: String, info: WorkInfo?, meta: re.muwmix.yuma.download.TrackedDownloadMeta?): TrackDownloadSnapshot {
                val title = meta?.title.orEmpty()
                if (info?.state == WorkInfo.State.SUCCEEDED &&
                    info.outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE) == FlacDownloader.FALLBACK_SOURCE_YOUTUBE
                ) {
                    val ytId = info.outputData.getString(FlacDownloader.OUT_FALLBACK_ID) ?: id
                    return youtubeSnapshot(id, title, youtubeDownloads[ytId])
                }
                // O WorkManager esquece as tarefas antigas: num pedido lido do disco, quem diz se a faixa terminou é o arquivo.
                val isForgotten = info == null && job.restored && meta != null && job.phase != PlaylistDownloadPhase.CANCELLED
                if (isForgotten && youtubeDownloads[id]?.state == Download.STATE_COMPLETED) {
                    return youtubeSnapshot(id, title, youtubeDownloads[id])
                }
                var transferState = when (info?.state) {
                    WorkInfo.State.SUCCEEDED -> TrackTransferState.SUCCEEDED
                    WorkInfo.State.RUNNING ->
                        if (info.progress.getBoolean("active", false)) TrackTransferState.DOWNLOADING
                        else TrackTransferState.QUEUED
                    WorkInfo.State.FAILED -> TrackTransferState.FAILED
                    WorkInfo.State.CANCELLED -> TrackTransferState.CANCELLED
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.BLOCKED,
                    -> TrackTransferState.QUEUED
                    null ->
                        when {
                            isForgotten -> TrackTransferState.SUCCEEDED
                            job.phase == PlaylistDownloadPhase.CANCELLED -> TrackTransferState.CANCELLED
                            else -> TrackTransferState.QUEUED
                        }
                }
                if (transferState == TrackTransferState.SUCCEEDED && meta != null) {
                    // O registro do download vem primeiro: a pasta leva o nome do álbum do Qobuz, que pode não ser o da playlist.
                    val present = fileCheck.getOrPut(id) {
                        LocalAudioIndex.known(context, id) != null ||
                            FlacDownloader.findHealthyLocalAudio(
                                context = context,
                                title = meta.title,
                                artist = meta.artist,
                                album = meta.album,
                            ) != null
                    }
                    if (!present) transferState = TrackTransferState.FAILED
                }
                val bytes = when (transferState) {
                    TrackTransferState.SUCCEEDED -> info?.outputData?.getLong(FlacDownloader.OUT_BYTES, 0L) ?: 0L
                    TrackTransferState.DOWNLOADING -> info?.progress?.getLong("done", 0L) ?: 0L
                    else -> 0L
                }
                val totalBytes = if (transferState == TrackTransferState.DOWNLOADING) {
                    info?.progress?.getLong("total", -1L) ?: -1L
                } else {
                    -1L
                }
                val speed = if (transferState == TrackTransferState.DOWNLOADING) {
                    info?.progress?.getLong("speed", 0L) ?: 0L
                } else {
                    0L
                }
                return TrackDownloadSnapshot(
                    songId = id,
                    title = title,
                    state = transferState,
                    bytesDownloaded = bytes,
                    bytesTotal = totalBytes,
                    speedBytesPerSec = speed,
                )
            }

            val trackStates: Map<String, TrackDownloadSnapshot> =
                if (job.format == PlaylistDownloadFormat.YOUTUBE) {
                    job.trackedIds.associateWith { id ->
                        val dl = youtubeDownloads[id]
                        val meta = job.trackedMeta[id]
                        val qobuzFallback = qobuzById[id]
                        if ((dl == null || dl.state == Download.STATE_FAILED) && qobuzFallback != null) {
                            qobuzSnapshot(id, qobuzFallback, meta)
                        } else {
                            youtubeSnapshot(id, meta?.title.orEmpty(), dl)
                        }
                    }
                } else {
                    job.trackedIds.associateWith { id ->
                        qobuzSnapshot(id, qobuzById[id], job.trackedMeta[id])
                    }
                }
            PlaylistDownloadProgressCalculator.compute(
                job = job,
                trackStates = trackStates,
                nowElapsedMs = android.os.SystemClock.elapsedRealtime(),
            )
        }
            .flowOn(Dispatchers.IO)
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    val currentOnSnapshotChange by rememberUpdatedState(onSnapshotChange)
    LaunchedEffect(downloadSnapshot) { currentOnSnapshotChange(downloadSnapshot) }
    val snap = downloadSnapshot ?: return
    SpotifyPlaylistDownloadPanel(
        snapshot = snap,
        onCancelAll = {
            PlaylistDownloadCoordinator.cancel(
                context = context,
                playlistId = playlistId,
                completedYoutubeIds = downloadUtil.completedDownloadIds.value,
            )
        },
        onCancelTrack = { songId ->
            PlaylistDownloadCoordinator.cancelTrack(
                context = context,
                playlistId = playlistId,
                songId = songId,
                completedYoutubeIds = downloadUtil.completedDownloadIds.value,
            )
        },
        onRetryFailed = {
            snap.failedSongIds.forEach { fileCheck.remove(it) }
            PlaylistDownloadCoordinator.retryFailed(
                context = context,
                playlistId = playlistId,
                failedSongIds = snap.failedSongIds,
            )
        },
        onRetryTrack = { songId ->
            fileCheck.remove(songId)
            PlaylistDownloadCoordinator.retryFailed(
                context = context,
                playlistId = playlistId,
                failedSongIds = listOf(songId),
            )
        },
        onResume = onResume?.let { resume -> { resume(snap.format) } },
        onDismiss = {
            PlaylistDownloadCoordinator.dismiss(playlistId, context)
        },
        modifier = modifier,
    )
}

/** Downloads do YouTube Music que ainda estão na fila ou baixando (para não pedir de novo). */
fun DownloadUtil.pendingYoutubeIds(): Set<String> =
    downloads.value.filterValues { dl ->
        dl.state == Download.STATE_QUEUED ||
            dl.state == Download.STATE_DOWNLOADING ||
            dl.state == Download.STATE_RESTARTING
    }.keys
