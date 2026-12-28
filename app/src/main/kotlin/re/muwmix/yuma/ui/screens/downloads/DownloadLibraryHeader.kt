/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.scheduler.Requirements
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.FlacDownloadChargingOnlyKey
import re.muwmix.yuma.constants.FlacDownloadWifiOnlyKey
import re.muwmix.yuma.downloads.DownloadBatchProgress
import re.muwmix.yuma.downloads.QobuzQueueUiModel
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.utils.formatFileSize
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.viewmodels.DownloadFormatFilter
import re.muwmix.yuma.viewmodels.DownloadedSummary

private const val PROGRESS_ANIMATION_MS = 400
private val BarHeight = 6.dp

/** Topo de Downloads: espaço ocupado, quantas músicas e quanto sobra no aparelho. */
@Composable
internal fun DownloadUsageCard(
    summary: DownloadedSummary,
    freeBytes: Long,
    margin: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .padding(horizontal = margin)
            .fillMaxWidth()
            .clip(RoundedCornerShape(ZeroRadius.Medium))
            .background(colors.surfaceContainer)
            .padding(16.dp),
    ) {
        Text(
            text = formatFileSize(summary.sizeBytes),
            style = MaterialTheme.typography.headlineMedium,
            color = colors.onSurface,
        )
        Text(
            text =
                joinByBullet(
                    pluralStringResource(R.plurals.n_song, summary.songCount, summary.songCount),
                    if (freeBytes > 0L) stringResource(R.string.downloads_free_space, formatFileSize(freeBytes)) else null,
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        UsageBar(summary, Modifier.padding(top = 10.dp, bottom = 6.dp))
        val filesLabel = if (summary.mp3Count > 0) FILES_LABEL else FLAC_LABEL
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (summary.flacCount > 0) UsageLegend(colors.primary, filesLabel, summary.flacBytes)
            if (summary.youtubeCount > 0) UsageLegend(colors.onSurfaceVariant, YOUTUBE_LABEL, summary.youtubeBytes)
        }
    }
}

/** Proporção do espaço ocupado pelos downloads entre FLAC/MP3 e YouTube (espelha exatamente a legenda abaixo). */
@Composable
private fun UsageBar(summary: DownloadedSummary, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(BarHeight)
            .clip(CircleShape)
            .background(colors.surfaceContainerHighest),
    ) {
        val total = summary.sizeBytes.coerceAtLeast(1L).toFloat()
        val hasFlac = summary.flacBytes > 0L
        val hasYoutube = summary.youtubeBytes > 0L
        val rawFlac = summary.flacBytes / total
        val rawYoutube = summary.youtubeBytes / total
        val flacWeight =
            when {
                !hasFlac -> 0f
                hasYoutube -> rawFlac.coerceIn(MIN_SEGMENT_WEIGHT, 1f - MIN_SEGMENT_WEIGHT)
                else -> 1f
            }
        val youtubeWeight =
            when {
                !hasYoutube -> 0f
                hasFlac -> (1f - flacWeight).coerceAtLeast(MIN_SEGMENT_WEIGHT)
                else -> 1f
            }
        if (flacWeight > 0f) Box(Modifier.weight(flacWeight).fillMaxHeight().background(colors.primary))
        if (youtubeWeight > 0f) Box(Modifier.weight(youtubeWeight).fillMaxHeight().background(colors.onSurfaceVariant))
    }
}

private const val MIN_SEGMENT_WEIGHT = 0.025f
private const val FLAC_LABEL = "FLAC"

@Composable
private fun UsageLegend(color: Color, label: String, bytes: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = "$label ${formatFileSize(bytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

private const val FILES_LABEL = "FLAC/MP3"

/** Resumo do lote em "Baixando agora": quanto falta, a velocidade e o que vale para todas. */
@Composable
internal fun DownloadBatchStatus(
    batch: DownloadBatchProgress?,
    queue: QobuzQueueUiModel,
    speedBytesPerSecond: Long,
    notMetRequirements: Int,
    hasFailures: Boolean,
    margin: Dp,
    onRetryFailed: () -> Unit,
    onCancelAll: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val waiting = waitingReason(queue, speedBytesPerSecond, notMetRequirements)
    val status =
        joinByBullet(
            batch?.let { stringResource(R.string.downloads_batch_progress, it.completed, it.total) },
            if (speedBytesPerSecond > 0L) stringResource(R.string.download_speed, formatFileSize(speedBytesPerSecond)) else null,
            batch?.failed?.takeIf { it > 0 }?.let { stringResource(R.string.download_batch_failed_only, it) },
            if (queue.fallbackCount > 0) stringResource(R.string.downloads_went_to_youtube, queue.fallbackCount) else null,
        )
    Column(Modifier.padding(horizontal = margin)) {
        if (status.isNotEmpty()) {
            Text(text = status, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (waiting != null) {
            Text(text = waiting, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        }
        if (batch != null) {
            val fraction =
                animateFloatAsState(
                    targetValue = batch.fraction,
                    animationSpec = if (LocalAnimationsDisabled.current) snap() else tween(PROGRESS_ANIMATION_MS),
                    label = "downloadBatchProgress",
                )
            LinearProgressIndicator(
                progress = { fraction.value },
                color = colors.onSurface,
                trackColor = colors.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (hasFailures) BatchAction(R.string.retry_failed_downloads, onRetryFailed)
            BatchAction(R.string.playlist_download_cancel_all, onCancelAll)
        }
    }
}

@Composable
internal fun BatchAction(@StringRes labelRes: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .yumaClickable(onClick = onClick),
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Por que a fila está parada, quando é a rede ou o carregador que falta. */
@Composable
private fun waitingReason(queue: QobuzQueueUiModel, speedBytesPerSecond: Long, notMetRequirements: Int): String? {
    val (isWifiOnly) = rememberPreference(FlacDownloadWifiOnlyKey, false)
    val (isChargingOnly) = rememberPreference(FlacDownloadChargingOnlyKey, false)
    val isFlacStuck = queue.waitingCount > 0 && speedBytesPerSecond == 0L
    val needsWifi = (notMetRequirements and Requirements.NETWORK_UNMETERED) != 0 || (isFlacStuck && isWifiOnly)
    val needsCharger = (notMetRequirements and Requirements.DEVICE_CHARGING) != 0 || (isFlacStuck && isChargingOnly)
    return when {
        (notMetRequirements and Requirements.NETWORK) != 0 -> stringResource(R.string.downloads_waiting_network)
        needsWifi && needsCharger -> stringResource(R.string.download_waiting_wifi_and_charging)
        needsWifi -> stringResource(R.string.download_waiting_wifi)
        needsCharger -> stringResource(R.string.download_waiting_charging)
        else -> null
    }
}

@Composable
internal fun DownloadFormatChips(
    selected: DownloadFormatFilter,
    onSelect: (DownloadFormatFilter) -> Unit,
    margin: Dp,
    showMp3: Boolean = true,
) {
    val visibleFormats =
        if (showMp3 || selected == DownloadFormatFilter.MP3) {
            DownloadFormatFilter.entries
        } else {
            DownloadFormatFilter.entries.filterNot { it == DownloadFormatFilter.MP3 }
        }
    LazyRow(
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
    ) {
        items(visibleFormats, key = { it.name }) { format ->
            YumaChip(
                label =
                    when (format) {
                        DownloadFormatFilter.ALL -> stringResource(R.string.downloads_filter_all)
                        DownloadFormatFilter.FLAC -> "FLAC"
                        DownloadFormatFilter.HIRES_24BIT -> stringResource(R.string.downloads_filter_hires_24bit)
                        DownloadFormatFilter.MP3 -> "MP3"
                        DownloadFormatFilter.YOUTUBE -> YOUTUBE_LABEL
                    },
                selected = format == selected,
                onClick = { onSelect(format) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics {
                        role = Role.RadioButton
                        this.selected = format == selected
                    },
            )
        }
    }
}
