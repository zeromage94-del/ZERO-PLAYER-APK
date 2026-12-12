/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.download.QobuzDownloadedItem
import moe.rukamori.archivetune.downloads.DownloadEntryUiModel
import moe.rukamori.archivetune.downloads.DownloadMediaType
import moe.rukamori.archivetune.downloads.DownloadSectionUiModel
import moe.rukamori.archivetune.downloads.QobuzQueueUiModel
import moe.rukamori.archivetune.ui.component.EmptyPlaceholder
import moe.rukamori.archivetune.ui.screens.settings.components.segmentedSettingsItemShape
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.ui.theme.LocalYumaColors
import moe.rukamori.archivetune.ui.theme.YumaSegmentPosition
import moe.rukamori.archivetune.ui.theme.yumaGlassCard
import moe.rukamori.archivetune.ui.utils.formatFileSize
import moe.rukamori.archivetune.ui.theme.yumaSegmentPosition

private const val CONTENT_TYPE_SECTION_HEADER = "download_section_header"
private const val CONTENT_TYPE_STATUS_BAR = "download_status_bar"
private const val CONTENT_TYPE_DOWNLOAD_ENTRY = "download_entry"
private const val CONTENT_TYPE_CHILD_ENTRY = "download_child_entry"
private const val CONTENT_TYPE_SECTION_SPACER = "download_section_spacer"

private data class InProgressSummary(
    val activeEntries: List<DownloadEntryUiModel>,
    val uniqueSongCount: Int,
    val totalSpeedBytesPerSecond: Long,
    val allPaused: Boolean,
    val failedSongIds: List<String>,
)

@Composable
internal fun DownloadSections(
    sections: List<DownloadSectionUiModel>,
    inProgress: Boolean,
    query: String,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRetryFailedEntry: (DownloadEntryUiModel) -> Unit = onResumeEntry,
    onRetryAllFailed: (Collection<String>) -> Unit = {},
    qobuzItems: List<QobuzDownloadedItem> = emptyList(),
    onPlayQobuz: (QobuzDownloadedItem) -> Unit = {},
    onRemoveQobuz: (List<QobuzDownloadedItem>) -> Unit = {},
    qobuzQueue: QobuzQueueUiModel = QobuzQueueUiModel.Empty,
    onCancelQobuzQueue: () -> Unit = {},
    onCancelAll: () -> Unit = {},
) {
    var expandedItemIds by remember { mutableStateOf(emptySet<String>()) }
    if (sections.isEmpty() && (if (inProgress) qobuzQueue.count == 0 else qobuzItems.isEmpty())) {
        EmptyPlaceholder(
            icon =
                if (query.isNotBlank()) {
                    R.drawable.search
                } else if (inProgress) {
                    R.drawable.download
                } else {
                    R.drawable.offline
                },
            text =
                stringResource(
                    if (query.isNotBlank()) {
                        R.string.no_matching_downloads
                    } else if (inProgress) {
                        R.string.no_downloads_in_progress
                    } else {
                        R.string.no_downloads
                    },
                ),
            modifier = Modifier.padding(contentPadding),
        )
        return
    }

    val layoutDirection = LocalLayoutDirection.current
    val playerPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()

    val inProgressSummary =
        remember(sections, inProgress) {
            if (!inProgress) {
                null
            } else {
                val activeEntries = sections.flatMap { it.entries }
                val uniqueSongCount = sections.flatMap { it.songIds }.distinct().size
                val totalSpeedBytesPerSecond =
                    sections.firstOrNull { it.mediaType == DownloadMediaType.SONG }?.speedBytesPerSecond
                        ?: sections.sumOf { it.speedBytesPerSecond }
                val allPaused = activeEntries.isNotEmpty() && activeEntries.all { it.paused }
                val failedSongIds =
                    sections
                        .filter { it.mediaType == DownloadMediaType.SONG }
                        .flatMap { section -> section.entries.filter { it.failed }.flatMap { it.songIds } }
                        .ifEmpty {
                            // Coleções (álbum/playlist): só as faixas que falharam, nunca a coleção inteira.
                            activeEntries
                                .filter { it.failedCount > 0 || it.failed }
                                .flatMap { entry ->
                                    if (entry.children.isNotEmpty()) {
                                        entry.children.filter { it.failed }.flatMap { it.songIds }
                                    } else if (entry.failed && entry.songIds.size == 1) {
                                        entry.songIds
                                    } else {
                                        emptyList()
                                    }
                                }
                        }.distinct()
                InProgressSummary(
                    activeEntries = activeEntries,
                    uniqueSongCount = uniqueSongCount,
                    totalSpeedBytesPerSecond = totalSpeedBytesPerSecond,
                    allPaused = allPaused,
                    failedSongIds = failedSongIds,
                )
            }
        }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding =
            PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection) + SettingsDimensions.ScreenHorizontalPadding,
                top = contentPadding.calculateTopPadding() + 8.dp,
                end = contentPadding.calculateEndPadding(layoutDirection) + SettingsDimensions.ScreenHorizontalPadding,
                bottom = playerPadding.calculateBottomPadding() + SettingsDimensions.ScreenBottomPadding,
            ),
        verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SegmentedItemGap),
    ) {
        if (inProgress && inProgressSummary != null) {
            val activeEntries = inProgressSummary.activeEntries
            val uniqueSongCount = inProgressSummary.uniqueSongCount
            val totalSpeedBytesPerSecond = inProgressSummary.totalSpeedBytesPerSecond
            val allPaused = inProgressSummary.allPaused
            val failedSongIds = inProgressSummary.failedSongIds

            item(
                key = "in_progress_status_bar",
                contentType = CONTENT_TYPE_STATUS_BAR,
            ) {
                DownloadInProgressStatusBar(
                    songCount = uniqueSongCount + qobuzQueue.count,
                    speedBytesPerSecond = totalSpeedBytesPerSecond + qobuzQueue.speedBytesPerSecond,
                    canPause = activeEntries.isNotEmpty(),
                    allPaused = allPaused,
                    hasFailedSongs = failedSongIds.isNotEmpty(),
                    onPauseAll = { sections.forEach(onPauseSection) },
                    onResumeAll = { sections.forEach(onResumeSection) },
                    onRetryAllFailed = { onRetryAllFailed(failedSongIds) },
                    onCancelAll = onCancelAll,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                )
            }

            item(
                key = "in_progress_status_gap",
                contentType = CONTENT_TYPE_SECTION_SPACER,
            ) {
                Spacer(Modifier.height(6.dp))
            }

            qobuzQueueItem(queue = qobuzQueue, onCancel = onCancelQobuzQueue)

            itemsIndexed(
                items = activeEntries,
                key = { _, entry -> "progress:${entry.id}" },
                contentType = { _, _ -> CONTENT_TYPE_DOWNLOAD_ENTRY },
            ) { index, entry ->
                DownloadEntry(
                    entry = entry,
                    inProgress = true,
                    shape = segmentedSettingsItemShape(index, activeEntries.size),
                    position = yumaSegmentPosition(index, activeEntries.size),
                    onOpen = { onOpenEntry(entry) },
                    onPause = { onPauseEntry(entry) },
                    onResume = { onResumeEntry(entry) },
                    onRemove = { onRemoveEntry(entry) },
                    onRetryFailed = { onRetryFailedEntry(entry) },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                )
            }
        } else {
            qobuzDownloadSection(
                items = qobuzItems,
                onPlay = onPlayQobuz,
                onRemoveAll = { onRemoveQobuz(qobuzItems) },
                onRemove = { onRemoveQobuz(listOf(it)) },
            )
            sections.forEach { section ->
                item(
                    key = "header:${section.mediaType}",
                    contentType = CONTENT_TYPE_SECTION_HEADER,
                ) {
                    DownloadSectionHeader(
                        section = section,
                        inProgress = false,
                        onPause = { onPauseSection(section) },
                        onResume = { onResumeSection(section) },
                        onRemove = { onRequestRemoveSection(section) },
                        modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                    )
                }

                item(key = "header_gap:${section.mediaType}") {
                    Spacer(Modifier.height(6.dp))
                }

                val entries = section.entries
                // Uma coleção expandida vira um grupo próprio (pai + filhas); as entradas recolhidas
                // vizinhas formam grupos separados, cada um com cantos arredondados nas pontas.
                val collapsedSegments =
                    downloadCollapsedSegments(entries.map { it.id in expandedItemIds && it.children.isNotEmpty() })
                entries.forEachIndexed { entryIndex, entry ->
                    val isExpanded = entry.id in expandedItemIds
                    val hasChildren = isExpanded && entry.children.isNotEmpty()
                    val groupCount = if (hasChildren) 1 + entry.children.size else collapsedSegments[entryIndex].second
                    val parentIndex = if (hasChildren) 0 else collapsedSegments[entryIndex].first
                    val entryShape = segmentedSettingsItemShape(parentIndex, groupCount)
                    val entryPosition = yumaSegmentPosition(parentIndex, groupCount)

                    item(
                        key = entry.id,
                        contentType = CONTENT_TYPE_DOWNLOAD_ENTRY,
                    ) {
                        DownloadEntry(
                            entry = entry,
                            inProgress = false,
                            shape = entryShape,
                            position = entryPosition,
                            onOpen = { onOpenEntry(entry) },
                            onPause = { onPauseEntry(entry) },
                            onResume = { onResumeEntry(entry) },
                            onRemove = { onRequestRemoveEntry(entry) },
                            isExpanded = isExpanded,
                            onExpandToggle = {
                                expandedItemIds =
                                    if (isExpanded) {
                                        expandedItemIds - entry.id
                                    } else {
                                        expandedItemIds + entry.id
                                    }
                            },
                            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                        )
                    }

                    if (hasChildren) {
                        val expandedCount = 1 + entry.children.size
                        entry.children.forEachIndexed { childIndex, child ->
                            item(
                                key = "${entry.id}_child_${child.id}",
                                contentType = CONTENT_TYPE_CHILD_ENTRY,
                            ) {
                                DownloadChildEntryRow(
                                    child = child,
                                    segmentIndex = 1 + childIndex,
                                    segmentCount = expandedCount,
                                    onOpen = { onOpenEntry(child) },
                                    onRemove = { onRequestRemoveEntry(child) },
                                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                                )
                            }
                        }
                    }
                }

                item(
                    key = "spacer:${section.mediaType}",
                    contentType = CONTENT_TYPE_SECTION_SPACER,
                ) {
                    Spacer(Modifier.height(SettingsDimensions.SectionSpacing))
                }
            }
        }
    }
}

@Composable
private fun DownloadInProgressStatusBar(
    songCount: Int,
    speedBytesPerSecond: Long,
    canPause: Boolean,
    allPaused: Boolean,
    hasFailedSongs: Boolean,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onRetryAllFailed: () -> Unit,
    onCancelAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYumaColors.current
    val shape = RoundedCornerShape(SettingsDimensions.SegmentedCornerLarge)

    Box(
        modifier = modifier
            .yumaGlassCard(
                shape = shape,
                backgroundColor = colors.glassBackground,
                borderColor = colors.glassBorder,
                position = YumaSegmentPosition.Single,
                strokeWidth = SettingsDimensions.GlassBorderThickness,
            )
            .clip(shape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val countText = pluralStringResource(R.plurals.n_song, songCount, songCount)
            val speedText = stringResource(R.string.download_speed, formatFileSize(speedBytesPerSecond))

            Text(
                text = "$countText · $speedText",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasFailedSongs) {
                    YdsHeaderActionButton(
                        icon = R.drawable.replay,
                        contentDescription = stringResource(R.string.retry_failed_downloads),
                        onClick = onRetryAllFailed,
                    )
                }
                // Pausar só existe nos downloads do YouTube Music.
                if (canPause) {
                    YdsHeaderActionButton(
                        icon = if (allPaused) R.drawable.play else R.drawable.pause,
                        contentDescription = stringResource(
                            if (allPaused) R.string.resume_download else R.string.pause_download,
                        ),
                        onClick = if (allPaused) onResumeAll else onPauseAll,
                    )
                }
                YdsHeaderActionButton(
                    icon = R.drawable.close,
                    contentDescription = stringResource(android.R.string.cancel),
                    onClick = onCancelAll,
                )
            }
        }
    }
}

/**
 * Para cada entrada, (índice, tamanho) do grupo contíguo de entradas recolhidas a que pertence.
 * Entradas expandidas quebram o grupo; o valor delas não é usado (ficam com (0, 1)).
 */
internal fun downloadCollapsedSegments(expanded: List<Boolean>): List<Pair<Int, Int>> {
    val result = ArrayList<Pair<Int, Int>>(expanded.size)
    var start = 0
    while (start < expanded.size) {
        if (expanded[start]) {
            result += 0 to 1
            start++
            continue
        }
        var end = start
        while (end < expanded.size && !expanded[end]) end++
        val count = end - start
        for (k in 0 until count) result += k to count
        start = end
    }
    return result
}