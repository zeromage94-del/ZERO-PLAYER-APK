package re.muwmix.yuma.ui.screens.playlist.spotify

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.system.Os
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadFormatOptions
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.PlaylistDownloadSnapshot
import re.muwmix.yuma.download.PlaylistOfflineStatus
import re.muwmix.yuma.download.TrackTransferState
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync

@Composable
internal fun PlaylistDownloadFormatDialog(
    playlistName: String,
    trackCount: Int,
    canDownloadQobuz: Boolean,
    initialFormat: PlaylistDownloadFormat,
    onDismiss: () -> Unit,
    onConfirm: (PlaylistDownloadFormat) -> Unit,
    isAlbum: Boolean = false,
    isSingleTrack: Boolean = false,
    /** Músicas avulsas escolhidas na seleção: não há playlist com nome para citar. */
    isSelection: Boolean = false,
    /** Músicas de um artista, do histórico etc.: também não é uma playlist. */
    isSongList: Boolean = false,
) {
    val safeInitial = PlaylistDownloadFormatOptions.initialSelection(initialFormat, canDownloadQobuz)
    var selected by remember(safeInitial) { mutableStateOf(safeInitial) }
    val context = LocalContext.current
    val freeBytes by produceState<Long?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { availableDownloadBytes(context.applicationContext) }
    }
    val flacQuality by produceState(initialValue = FlacQuality.HI_RES) {
        value = withContext(Dispatchers.IO) {
            context.applicationContext.dataStore
                .getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name)
                .toEnum(FlacQuality.HI_RES)
        }
    }
    val selectedEstimatedBytes = remember(trackCount, selected, flacQuality) {
        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, selected, flacQuality)
    }
    val lowSpaceWarning = freeBytes?.let { selectedEstimatedBytes > it } == true

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.download),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text =
                    when {
                        isSingleTrack -> stringResource(R.string.action_download)
                        isAlbum -> stringResource(R.string.album_download_title)
                        isSelection -> stringResource(R.string.selection_download_title)
                        isSongList -> stringResource(R.string.download_all_songs)
                        else -> stringResource(R.string.playlist_download_title)
                    },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val freeLabel = freeBytes?.let {
                    " · " + stringResource(R.string.playlist_download_free_space, PlaylistDownloadProgressCalculator.formatBytes(it))
                }.orEmpty()
                val songCount = pluralStringResource(R.plurals.n_song, trackCount, trackCount)
                Text(
                    text =
                        if (isSelection) {
                            stringResource(R.string.selection_download_summary, songCount, freeLabel)
                        } else {
                            stringResource(R.string.playlist_download_summary, playlistName, songCount, freeLabel)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val free = freeBytes
                if (lowSpaceWarning && free != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.playlist_download_low_space,
                                PlaylistDownloadProgressCalculator.formatBytes(selectedEstimatedBytes),
                                PlaylistDownloadProgressCalculator.formatBytes(free),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                // As 3 opções aparecem SEMPRE (Spotify e YouTube Music): FLAC, MP3 320 e YouTube Music.
                for (option in PlaylistDownloadFormatOptions.options(canDownloadQobuz)) {
                    val est = PlaylistDownloadProgressCalculator.formatBytes(
                        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, option.format, flacQuality),
                    )
                    val (optionTitle, optionSubtitle) = when (option.format) {
                        PlaylistDownloadFormat.FLAC ->
                            stringResource(R.string.playlist_format_flac_title) to
                                if (canDownloadQobuz) stringResource(R.string.playlist_format_flac_desc, est)
                                else stringResource(R.string.playlist_format_flac_needs_qobuz)
                        PlaylistDownloadFormat.MP3_320 ->
                            stringResource(R.string.playlist_format_mp3_title) to
                                if (canDownloadQobuz) stringResource(R.string.playlist_format_mp3_desc, est)
                                else stringResource(R.string.playlist_format_mp3_needs_qobuz)
                        PlaylistDownloadFormat.YOUTUBE ->
                            stringResource(R.string.playlist_format_youtube_title) to
                                stringResource(R.string.playlist_format_youtube_desc, est)
                    }
                    FormatOptionCard(
                        title = optionTitle,
                        subtitle = optionSubtitle,
                        selected = selected == option.format,
                        enabled = option.enabled,
                        onClick = { selected = option.format },
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected) }) {
                Text(stringResource(R.string.playlist_download_now))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun FormatOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = if (enabled) onClick else null,
                enabled = enabled,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpotifyPlaylistDownloadPanel(
    snapshot: PlaylistDownloadSnapshot,
    onCancelAll: () -> Unit,
    onCancelTrack: (String) -> Unit,
    onRetryFailed: () -> Unit,
    onRetryTrack: ((String) -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showQueueDetails by remember { mutableStateOf(false) }
    var showFailedDetails by remember { mutableStateOf(false) }
    val statusText = playlistStatusLabel(snapshot.status)
    val formatText = when (snapshot.format) {
        PlaylistDownloadFormat.FLAC -> "FLAC"
        PlaylistDownloadFormat.MP3_320 -> "MP3 320"
        PlaylistDownloadFormat.YOUTUBE -> "YouTube"
    }
    val smoothProgress by animateFloatAsState(
        targetValue = snapshot.progressFraction,
        animationSpec = tween(durationMillis = 350),
        label = "playlist_download_progress",
    )
    val pct = (snapshot.progressFraction * 100f).toInt().coerceIn(0, 100)
    val etaText = PlaylistDownloadProgressCalculator.formatEta(snapshot.estimatedRemainingSeconds)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(
                            when (snapshot.status) {
                                PlaylistOfflineStatus.COMPLETED -> R.drawable.offline
                                PlaylistOfflineStatus.FAILED -> R.drawable.error
                                else -> R.drawable.download
                            },
                        ),
                        contentDescription = null,
                        tint = when (snapshot.status) {
                            PlaylistOfflineStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                            PlaylistOfflineStatus.FAILED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "$statusText · $formatText",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (snapshot.status == PlaylistOfflineStatus.PROCESSING && snapshot.progressFraction <= 0f) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { smoothProgress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Métricas de transferência em tempo real
            if (snapshot.speedBytesPerSec > 0L || snapshot.bytesTransferred > 0L || etaText != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (snapshot.speedBytesPerSec > 0L) {
                        Text(
                            text = PlaylistDownloadProgressCalculator.formatSpeed(snapshot.speedBytesPerSec),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (snapshot.averageSpeedBytesPerSec > 0L && snapshot.averageSpeedBytesPerSec != snapshot.speedBytesPerSec) {
                        Text(
                            text = stringResource(R.string.playlist_download_average, PlaylistDownloadProgressCalculator.formatSpeed(snapshot.averageSpeedBytesPerSec)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (snapshot.bytesTransferred > 0L) {
                        val estTotal = if (snapshot.estimatedTotalBytes > snapshot.bytesTransferred) {
                            " / ~${PlaylistDownloadProgressCalculator.formatBytes(snapshot.estimatedTotalBytes)}"
                        } else {
                            ""
                        }
                        Text(
                            text = "${PlaylistDownloadProgressCalculator.formatBytes(snapshot.bytesTransferred)}$estTotal",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (etaText != null) {
                        Text(
                            text = stringResource(R.string.playlist_download_remaining, etaText),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Contadores detalhados
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val identified = (snapshot.total - snapshot.identifying).coerceAtLeast(0)
                MetricPill(stringResource(R.string.playlist_download_identified, identified, snapshot.total))
                MetricPill(stringResource(R.string.playlist_download_downloaded_count, snapshot.totalCompleted))
                if (snapshot.identifying > 0) MetricPill(stringResource(R.string.playlist_download_identifying_count, snapshot.identifying))
                if (snapshot.downloading > 0) MetricPill(stringResource(R.string.playlist_download_downloading_count, snapshot.downloading))
                if (snapshot.queued > 0) MetricPill(stringResource(R.string.playlist_download_queued_count, snapshot.queued))
                if (snapshot.totalErrors > 0) {
                    MetricPill(
                        text = stringResource(R.string.playlist_download_errors_count, snapshot.totalErrors),
                        isError = true,
                    )
                }
            }

            // Ações do painel: passam para a linha de baixo quando não cabem
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (snapshot.activeTracks.isNotEmpty()) {
                    TextButton(onClick = {
                        showQueueDetails = !showQueueDetails
                        if (showQueueDetails) showFailedDetails = false
                    }) {
                        Text(
                            if (showQueueDetails) stringResource(R.string.playlist_download_hide_queue)
                            else stringResource(R.string.playlist_download_show_queue, snapshot.activeTracks.size),
                        )
                    }
                }
                if (snapshot.failedTracks.isNotEmpty() && onRetryTrack != null) {
                    TextButton(onClick = {
                        showFailedDetails = !showFailedDetails
                        if (showFailedDetails) showQueueDetails = false
                    }) {
                        Text(
                            if (showFailedDetails) stringResource(R.string.playlist_download_hide_errors)
                            else stringResource(R.string.playlist_download_show_errors, snapshot.failedTracks.size),
                        )
                    }
                }
                if (snapshot.canRetry) {
                    FilledTonalButton(onClick = onRetryFailed) {
                        Text(stringResource(R.string.playlist_download_retry_errors, snapshot.failedSongIds.size))
                    }
                }
                if (onResume != null &&
                    !snapshot.canCancel &&
                    (snapshot.status == PlaylistOfflineStatus.CANCELLED || snapshot.status == PlaylistOfflineStatus.PARTIAL)
                ) {
                    FilledTonalButton(onClick = onResume) {
                        Text(stringResource(R.string.playlist_download_resume))
                    }
                }
                if (snapshot.canCancel) {
                    OutlinedButton(onClick = onCancelAll) {
                        Text(stringResource(R.string.playlist_download_cancel_all))
                    }
                }
                if (snapshot.canDismiss) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.playlist_download_close))
                    }
                }
            }

            AnimatedVisibility(visible = showQueueDetails && snapshot.activeTracks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    snapshot.activeTracks.take(12).forEach { track ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title.ifBlank { track.songId },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val downloadingLabel = stringResource(R.string.playlist_status_downloading)
                                val queuedLabel = stringResource(R.string.playlist_status_queued)
                                val sub = when (track.state) {
                                    TrackTransferState.DOWNLOADING -> buildString {
                                        append(downloadingLabel)
                                        if (track.bytesTotal > 0L) {
                                            val p = ((track.bytesDownloaded * 100) / track.bytesTotal).toInt().coerceIn(0, 100)
                                            append(" · $p%")
                                        }
                                        if (track.speedBytesPerSec > 0L) {
                                            append(" · ${PlaylistDownloadProgressCalculator.formatSpeed(track.speedBytesPerSec)}")
                                        }
                                    }
                                    TrackTransferState.QUEUED -> queuedLabel
                                    else -> ""
                                }
                                if (sub.isNotEmpty()) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onCancelTrack(track.songId) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.close),
                                    contentDescription = stringResource(R.string.playlist_download_cancel_track),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    if (snapshot.activeTracks.size > 12) {
                        Text(
                            text = stringResource(R.string.playlist_download_more_queued, snapshot.activeTracks.size - 12),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showFailedDetails && snapshot.failedTracks.isNotEmpty() && onRetryTrack != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    snapshot.failedTracks.take(12).forEach { track ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = track.title.ifBlank { track.songId },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onRetryTrack?.invoke(track.songId) }) {
                                Text(stringResource(R.string.playlist_download_retry))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Linha skeleton animada (shimmer leve) exibida enquanto a playlist carrega do Spotify. */
@Composable
internal fun PlaylistTrackSkeletonRow(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton_alpha",
    )
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(placeholderColor, RoundedCornerShape(10.dp)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .height(14.dp)
                    .background(placeholderColor, RoundedCornerShape(6.dp)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(11.dp)
                    .background(placeholderColor, RoundedCornerShape(6.dp)),
            )
        }
    }
}

@Composable
private fun MetricPill(
    text: String,
    isError: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun playlistStatusLabel(status: PlaylistOfflineStatus): String = stringResource(
    when (status) {
        PlaylistOfflineStatus.NOT_DOWNLOADED -> R.string.playlist_status_not_downloaded
        PlaylistOfflineStatus.PROCESSING -> R.string.playlist_status_processing
        PlaylistOfflineStatus.QUEUED -> R.string.playlist_status_queued
        PlaylistOfflineStatus.DOWNLOADING -> R.string.playlist_status_downloading
        PlaylistOfflineStatus.PARTIAL -> R.string.playlist_status_partial
        PlaylistOfflineStatus.COMPLETED -> R.string.playlist_status_completed
        PlaylistOfflineStatus.FAILED -> R.string.playlist_status_failed
        PlaylistOfflineStatus.CANCELLED -> R.string.playlist_status_cancelled
    },
)

/**
 * Espaço livre do volume onde o download será gravado: a pasta SAF escolhida pelo usuário
 * quando houver (pode ser cartão SD), senão Music/ do armazenamento interno.
 */
internal suspend fun availableDownloadBytes(context: Context): Long? {
    val tree = context.dataStore.getAsync(DownloadLocationUriKey, "").takeIf { it.isNotEmpty() }?.let(Uri::parse)
    if (tree == null) {
        return runCatching {
            // Music/ZeroPlayer fica no mesmo volume de Music/: o espaço livre é o do volume.
            StatFs(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).path).availableBytes
        }.getOrNull()
    }
    return runCatching {
        val document = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.openFileDescriptor(document, "r")?.use { pfd ->
            val stat = Os.fstatvfs(pfd.fileDescriptor)
            stat.f_bavail * stat.f_frsize
        }
    }.getOrNull() ?: runCatching {
        // Provedores que não abrem diretório: "primary:" é o armazenamento interno.
        if (DocumentsContract.getTreeDocumentId(tree).startsWith("primary:")) {
            StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        } else {
            null
        }
    }.getOrNull()
}
