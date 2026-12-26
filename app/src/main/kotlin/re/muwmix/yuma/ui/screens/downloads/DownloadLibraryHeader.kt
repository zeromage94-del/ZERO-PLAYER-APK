/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalLayoutApi::class)

package re.muwmix.yuma.ui.screens.downloads

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.scheduler.Requirements
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.FlacDownloadChargingOnlyKey
import re.muwmix.yuma.constants.FlacDownloadWifiOnlyKey
import re.muwmix.yuma.downloads.DownloadBatchProgress
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.YumaSegmentPosition
import re.muwmix.yuma.ui.theme.yumaGlassCard
import re.muwmix.yuma.ui.utils.formatFileSize
import re.muwmix.yuma.viewmodels.DownloadFormatFilter
import re.muwmix.yuma.viewmodels.DownloadedSummary

private val ActionMinHeight = 48.dp
private const val PROGRESS_ANIMATION_MS = 400

/** Top of Downloaded: how many songs are listed, the space they take, and play or shuffle all of them. */
@Composable
internal fun DownloadedSummaryHeader(
    summary: DownloadedSummary,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    modifier: Modifier = Modifier,
    fallbackUpgradeCount: Int = 0,
    onUpgradeFallbackToFlac: () -> Unit = {},
    onCleanOrphans: (() -> Unit)? = null,
    isAuditingOrphans: Boolean = false,
) {
    Column(modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = pluralStringResource(R.plurals.n_song, summary.songCount, summary.songCount),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onCleanOrphans != null) {
                TextButton(
                    onClick = onCleanOrphans,
                    enabled = !isAuditingOrphans,
                    modifier = Modifier.heightIn(min = ActionMinHeight),
                ) {
                    if (isAuditingOrphans) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.downloads_clean_orphans_running),
                            maxLines = 1,
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.storage),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.downloads_clean_orphans),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.downloads_space_used, formatFileSize(summary.sizeBytes)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (summary.flacBytes > 0L || summary.youtubeBytes > 0L || summary.flacCount > 0 || summary.youtubeCount > 0) {
            Text(
                text = stringResource(
                    R.string.downloads_storage_breakdown,
                    summary.flacCount,
                    formatFileSize(summary.flacBytes),
                    summary.youtubeCount,
                    formatFileSize(summary.youtubeBytes),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = onPlayAll, modifier = Modifier.weight(1f).heightIn(min = ActionMinHeight)) {
                ActionLabel(R.drawable.play, stringResource(R.string.play_all))
            }
            FilledTonalButton(onClick = onShuffleAll, modifier = Modifier.weight(1f).heightIn(min = ActionMinHeight)) {
                ActionLabel(R.drawable.shuffle, stringResource(R.string.shuffle))
            }
        }
        if (fallbackUpgradeCount > 0) {
            FilledTonalButton(
                onClick = onUpgradeFallbackToFlac,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = ActionMinHeight),
            ) {
                ActionLabel(
                    icon = R.drawable.download,
                    text = pluralStringResource(
                        R.plurals.downloads_upgrade_fallback_flac,
                        fallbackUpgradeCount,
                        fallbackUpgradeCount,
                    ),
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ActionLabel(
    icon: Int,
    text: String,
    maxLines: Int = 1,
) {
    Icon(painter = painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(
        text = text,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
internal fun DownloadFormatChips(
    selected: DownloadFormatFilter,
    onSelect: (DownloadFormatFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.selectableGroup().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DownloadFormatFilter.entries.forEach { format ->
            YumaChip(
                label =
                    when (format) {
                        DownloadFormatFilter.ALL -> stringResource(R.string.downloads_filter_all)
                        DownloadFormatFilter.FLAC -> "FLAC"
                        DownloadFormatFilter.HIRES_24BIT -> stringResource(R.string.downloads_filter_hires_24bit)
                        DownloadFormatFilter.MP3 -> "MP3"
                        DownloadFormatFilter.YOUTUBE -> "YouTube"
                    },
                selected = format == selected,
                onClick = { onSelect(format) },
                modifier =
                    Modifier.semantics {
                        role = Role.RadioButton
                        this.selected = format == selected
                    },
            )
        }
    }
}

/** Top of In progress: how much of the batch is done, the speed now, and what can be done with all of it. */
@Composable
internal fun DownloadBatchCard(
    batch: DownloadBatchProgress?,
    songCount: Int,
    speedBytesPerSecond: Long,
    canPause: Boolean,
    allPaused: Boolean,
    hasFailedSongs: Boolean,
    notMetRequirements: Int = 0,
    qobuzWaitingCount: Int = 0,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onRetryAllFailed: () -> Unit,
    onCancelAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYumaColors.current
    val shape = RoundedCornerShape(SettingsDimensions.SegmentedCornerLarge)
    val (wifiOnlyPref) = rememberPreference(FlacDownloadWifiOnlyKey, false)
    val (chargingOnlyPref) = rememberPreference(FlacDownloadChargingOnlyKey, false)
    val waitingWifi =
        (notMetRequirements and Requirements.NETWORK_UNMETERED) != 0 ||
            (qobuzWaitingCount > 0 && speedBytesPerSecond == 0L && wifiOnlyPref)
    val waitingCharging =
        (notMetRequirements and Requirements.DEVICE_CHARGING) != 0 ||
            (qobuzWaitingCount > 0 && speedBytesPerSecond == 0L && chargingOnlyPref)
    val waitingLabel =
        when {
            waitingWifi && waitingCharging -> stringResource(R.string.download_waiting_wifi_and_charging)
            waitingWifi -> stringResource(R.string.download_waiting_wifi)
            waitingCharging -> stringResource(R.string.download_waiting_charging)
            else -> null
        }
    Column(
        modifier =
            modifier
                .yumaGlassCard(
                    shape = shape,
                    backgroundColor = colors.glassBackground,
                    borderColor = colors.glassBorder,
                    position = YumaSegmentPosition.Single,
                    strokeWidth = SettingsDimensions.GlassBorderThickness,
                ).clip(shape)
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text =
                    if (batch != null) {
                        stringResource(R.string.downloads_batch_progress, batch.completed, batch.total)
                    } else {
                        pluralStringResource(R.plurals.n_song, songCount, songCount)
                    },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (speedBytesPerSecond > 0L) {
                Text(
                    text = stringResource(R.string.download_speed, formatFileSize(speedBytesPerSecond)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        if (waitingLabel != null) {
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = waitingLabel,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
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
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            if (batch.failed > 0) {
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.error),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.download_batch_failed_only, batch.failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasFailedSongs) {
                FilledTonalButton(onClick = onRetryAllFailed, modifier = Modifier.heightIn(min = ActionMinHeight)) {
                    ActionLabel(R.drawable.replay, stringResource(R.string.retry_failed_downloads))
                }
            }
            // Pausar só existe nos downloads do YouTube Music.
            if (canPause) {
                TextButton(
                    onClick = if (allPaused) onResumeAll else onPauseAll,
                    modifier = Modifier.heightIn(min = ActionMinHeight),
                ) {
                    ActionLabel(
                        icon = if (allPaused) R.drawable.play else R.drawable.pause,
                        text = stringResource(if (allPaused) R.string.resume_download else R.string.pause_download),
                    )
                }
            }
            TextButton(onClick = onCancelAll, modifier = Modifier.heightIn(min = ActionMinHeight)) {
                ActionLabel(R.drawable.close, stringResource(R.string.playlist_download_cancel_all))
            }
        }
    }
}
