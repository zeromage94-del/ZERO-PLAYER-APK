package moe.rukamori.archivetune.ui.screens.playlist.spotify

import android.os.Environment
import android.os.StatFs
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.download.PlaylistDownloadProgressCalculator
import moe.rukamori.archivetune.download.PlaylistDownloadSnapshot
import moe.rukamori.archivetune.download.PlaylistOfflineStatus
import moe.rukamori.archivetune.download.TrackTransferState

@Composable
internal fun PlaylistDownloadFormatDialog(
    playlistName: String,
    trackCount: Int,
    canDownloadQobuz: Boolean,
    initialFormat: PlaylistDownloadFormat,
    onDismiss: () -> Unit,
    onConfirm: (PlaylistDownloadFormat) -> Unit,
) {
    val safeInitial = when {
        !canDownloadQobuz -> PlaylistDownloadFormat.YOUTUBE
        initialFormat == PlaylistDownloadFormat.YOUTUBE -> PlaylistDownloadFormat.FLAC
        else -> initialFormat
    }
    var selected by remember(safeInitial) { mutableStateOf(safeInitial) }
    val freeBytes = remember { availableDownloadBytes() }
    val selectedEstimatedBytes = remember(trackCount, selected) {
        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, selected)
    }
    val lowSpaceWarning = freeBytes != null && selectedEstimatedBytes > freeBytes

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
                text = "Baixar playlist completa",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val freeLabel = freeBytes?.let { " · Espaço livre: ${PlaylistDownloadProgressCalculator.formatBytes(it)}" }.orEmpty()
                Text(
                    text = "\"$playlistName\" · $trackCount músicas$freeLabel. Faixas já baixadas ou na fila serão puladas.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (lowSpaceWarning && freeBytes != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Atenção: o tamanho estimado (~${PlaylistDownloadProgressCalculator.formatBytes(selectedEstimatedBytes)}) pode superar o espaço livre (${PlaylistDownloadProgressCalculator.formatBytes(freeBytes)}). Considere MP3 320 kbps ou liberar espaço.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                if (canDownloadQobuz) {
                    val flacEst = PlaylistDownloadProgressCalculator.formatBytes(
                        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, PlaylistDownloadFormat.FLAC),
                    )
                    val mp3Est = PlaylistDownloadProgressCalculator.formatBytes(
                        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, PlaylistDownloadFormat.MP3_320),
                    )
                    FormatOptionCard(
                        title = "FLAC (Melhor qualidade)",
                        subtitle = "Lossless original do Qobuz (CD / Hi-Res), sem conversão · est. ~$flacEst.",
                        selected = selected == PlaylistDownloadFormat.FLAC,
                        enabled = true,
                        onClick = { selected = PlaylistDownloadFormat.FLAC },
                    )

                    FormatOptionCard(
                        title = "MP3 320 kbps",
                        subtitle = "MP3 320 kbps nativo do Qobuz (menor espaço, sem conversão) · est. ~$mp3Est.",
                        selected = selected == PlaylistDownloadFormat.MP3_320,
                        enabled = true,
                        onClick = { selected = PlaylistDownloadFormat.MP3_320 },
                    )
                } else {
                    val ytEst = PlaylistDownloadProgressCalculator.formatBytes(
                        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, PlaylistDownloadFormat.YOUTUBE),
                    )
                    FormatOptionCard(
                        title = "YouTube Music (sem licença Qobuz)",
                        subtitle = "Conecte sua conta Qobuz na Central de Serviços para baixar em FLAC ou MP3 320 · est. ~$ytEst.",
                        selected = selected == PlaylistDownloadFormat.YOUTUBE,
                        enabled = true,
                        onClick = { selected = PlaylistDownloadFormat.YOUTUBE },
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected) }) {
                Text("Baixar agora")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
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
                            text = "Média: ${PlaylistDownloadProgressCalculator.formatSpeed(snapshot.averageSpeedBytesPerSec)}",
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
                            text = "Restante: $etaText",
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
                MetricPill("Identificadas: $identified/${snapshot.total}")
                MetricPill("Baixadas: ${snapshot.totalCompleted}")
                if (snapshot.identifying > 0) MetricPill("Identificando: ${snapshot.identifying}")
                if (snapshot.downloading > 0) MetricPill("Baixando: ${snapshot.downloading}")
                if (snapshot.queued > 0) MetricPill("Na fila: ${snapshot.queued}")
                if (snapshot.totalErrors > 0) {
                    MetricPill(
                        text = "Erros: ${snapshot.totalErrors}",
                        isError = true,
                    )
                }
            }

            // Ações do painel
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (snapshot.activeTracks.isNotEmpty()) {
                    TextButton(onClick = {
                        showQueueDetails = !showQueueDetails
                        if (showQueueDetails) showFailedDetails = false
                    }) {
                        Text(if (showQueueDetails) "Ocultar fila" else "Ver fila (${snapshot.activeTracks.size})")
                    }
                }
                if (snapshot.failedTracks.isNotEmpty() && onRetryTrack != null) {
                    TextButton(onClick = {
                        showFailedDetails = !showFailedDetails
                        if (showFailedDetails) showQueueDetails = false
                    }) {
                        Text(if (showFailedDetails) "Ocultar erros" else "Ver erros (${snapshot.failedTracks.size})")
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (snapshot.canRetry) {
                    FilledTonalButton(onClick = onRetryFailed) {
                        Text("Tentar erros (${snapshot.failedSongIds.size})")
                    }
                }
                if (onResume != null &&
                    !snapshot.canCancel &&
                    (snapshot.status == PlaylistOfflineStatus.CANCELLED || snapshot.status == PlaylistOfflineStatus.PARTIAL)
                ) {
                    FilledTonalButton(onClick = onResume) {
                        Text("Retomar")
                    }
                }
                if (snapshot.canCancel) {
                    OutlinedButton(onClick = onCancelAll) {
                        Text("Cancelar tudo")
                    }
                }
                if (snapshot.canDismiss) {
                    TextButton(onClick = onDismiss) {
                        Text("Fechar")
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
                                val sub = when (track.state) {
                                    TrackTransferState.DOWNLOADING -> buildString {
                                        append("Baixando")
                                        if (track.bytesTotal > 0L) {
                                            val p = ((track.bytesDownloaded * 100) / track.bytesTotal).toInt().coerceIn(0, 100)
                                            append(" · $p%")
                                        }
                                        if (track.speedBytesPerSec > 0L) {
                                            append(" · ${PlaylistDownloadProgressCalculator.formatSpeed(track.speedBytesPerSec)}")
                                        }
                                    }
                                    TrackTransferState.QUEUED -> "Na fila"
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
                                    contentDescription = "Cancelar faixa",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    if (snapshot.activeTracks.size > 12) {
                        Text(
                            text = "+${snapshot.activeTracks.size - 12} faixas na fila…",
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
                                Text("Tentar")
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

internal fun playlistStatusLabel(status: PlaylistOfflineStatus): String = when (status) {
    PlaylistOfflineStatus.NOT_DOWNLOADED -> "Não baixada"
    PlaylistOfflineStatus.PROCESSING -> "Em processamento"
    PlaylistOfflineStatus.QUEUED -> "Na fila"
    PlaylistOfflineStatus.DOWNLOADING -> "Baixando"
    PlaylistOfflineStatus.PARTIAL -> "Parcialmente baixada"
    PlaylistOfflineStatus.COMPLETED -> "Baixada completamente"
    PlaylistOfflineStatus.FAILED -> "Com falhas"
    PlaylistOfflineStatus.CANCELLED -> "Cancelada"
}

private fun availableDownloadBytes(): Long? =
    runCatching {
        val yumaDir = java.io.File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "YumaPlayer",
        )
        val target = if (yumaDir.exists()) yumaDir else Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        StatFs(target.path).availableBytes
    }.getOrNull()
