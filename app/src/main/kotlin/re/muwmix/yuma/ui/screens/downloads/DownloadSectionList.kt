/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import re.muwmix.yuma.viewmodels.downloadedSummaryOf
import re.muwmix.yuma.viewmodels.DownloadFormatFilter
import re.muwmix.yuma.viewmodels.QobuzAlbumGroup
import re.muwmix.yuma.viewmodels.QobuzGroupMode
import re.muwmix.yuma.downloads.DownloadBatchProgress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.downloads.QobuzQueueUiModel
import re.muwmix.yuma.ui.component.EmptyPlaceholder
import re.muwmix.yuma.ui.screens.settings.components.segmentedSettingsItemShape
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.yumaSegmentPosition

private const val CONTENT_TYPE_SECTION_HEADER = "download_section_header"
private const val CONTENT_TYPE_FORMAT_CHIPS = "download_format_chips"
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
    onCancelEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRetryFailedEntry: (DownloadEntryUiModel) -> Unit = onResumeEntry,
    onRetryAllFailed: (Collection<String>) -> Unit = {},
    qobuzItems: List<QobuzDownloadedItem> = emptyList(),
    qobuzAlbumGroups: List<QobuzAlbumGroup> = emptyList(),
    qobuzGroupMode: QobuzGroupMode = QobuzGroupMode.TRACKS,
    onToggleQobuzGroupMode: () -> Unit = {},
    onPlayQobuzAlbum: (QobuzAlbumGroup) -> Unit = {},
    onPlayQobuz: (QobuzDownloadedItem) -> Unit = {},
    onPlayQobuzNext: (QobuzDownloadedItem) -> Unit = {},
    onAddQobuzToQueue: (QobuzDownloadedItem) -> Unit = {},
    onAddQobuzToPlaylist: (QobuzDownloadedItem) -> Unit = {},
    onGoToQobuzAlbum: (QobuzDownloadedItem) -> Unit = {},
    onGoToQobuzArtist: (QobuzDownloadedItem) -> Unit = {},
    onShareQobuz: (QobuzDownloadedItem) -> Unit = {},
    onShowQobuzDetails: (QobuzDownloadedItem) -> Unit = {},
    onRemoveQobuz: (List<QobuzDownloadedItem>) -> Unit = {},
    qobuzQueue: QobuzQueueUiModel = QobuzQueueUiModel.Empty,
    notMetRequirements: Int = 0,
    onPauseQobuzQueue: () -> Unit = {},
    onResumeQobuzQueue: () -> Unit = {},
    onCancelQobuzTrack: (String) -> Unit = {},
    onRetryFailedQobuzTrack: (re.muwmix.yuma.downloads.QobuzFailedItem) -> Unit = {},
    onFallbackQobuzTrackToYouTube: (re.muwmix.yuma.downloads.QobuzFailedItem) -> Unit = {},
    onDismissFailedQobuzTrack: (re.muwmix.yuma.downloads.QobuzFailedItem) -> Unit = {},
    onCancelQobuzQueue: () -> Unit = {},
    onCancelAll: () -> Unit = {},
    batch: DownloadBatchProgress? = null,
    formatFilter: DownloadFormatFilter = DownloadFormatFilter.ALL,
    onSelectFormat: (DownloadFormatFilter) -> Unit = {},
    onPlayAll: () -> Unit = {},
    onShuffleAll: () -> Unit = {},
    fallbackUpgradeCount: Int = 0,
    onUpgradeFallbackToFlac: () -> Unit = {},
    onCleanOrphans: (() -> Unit)? = null,
    isAuditingOrphans: Boolean = false,
) {
    var expandedItemIds by remember { mutableStateOf(emptySet<String>()) }
    var expandedQobuzAlbums by remember { mutableStateOf(emptySet<String>()) }
    var qobuzQueueExpanded by remember { mutableStateOf(false) }
    val nothingListed =
        sections.isEmpty() &&
            if (inProgress) qobuzQueue.count == 0 && qobuzQueue.failedCount == 0 else qobuzItems.isEmpty()
    // Com um formato escolhido os filtros continuam na tela, senão não haveria como voltar.
    if (nothingListed && (inProgress || formatFilter == DownloadFormatFilter.ALL)) {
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
                DownloadBatchCard(
                    batch = batch,
                    songCount = uniqueSongCount + qobuzQueue.count,
                    speedBytesPerSecond = totalSpeedBytesPerSecond + qobuzQueue.speedBytesPerSecond,
                    canPause = activeEntries.isNotEmpty(),
                    allPaused = allPaused,
                    hasFailedSongs = failedSongIds.isNotEmpty() || qobuzQueue.failedCount > 0,
                    notMetRequirements = notMetRequirements,
                    qobuzWaitingCount = qobuzQueue.waitingCount,
                    onPauseAll = { sections.forEach(onPauseSection) },
                    onResumeAll = { sections.forEach(onResumeSection) },
                    onRetryAllFailed = { onRetryAllFailed(failedSongIds) },
                    onCancelAll = onCancelAll,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                )
            }

            item(
                key = "in_progress_status_gap",
                contentType = CONTENT_TYPE_SECTION_SPACER,
            ) {
                Spacer(Modifier.height(6.dp))
            }

            qobuzQueueItem(
                queue = qobuzQueue,
                expanded = qobuzQueueExpanded,
                onToggleExpand = { qobuzQueueExpanded = !qobuzQueueExpanded },
                onPauseQueue = onPauseQobuzQueue,
                onResumeQueue = onResumeQobuzQueue,
                onCancelTrack = onCancelQobuzTrack,
                onCancel = onCancelQobuzQueue,
            )
            qobuzFailedItems(
                items = qobuzQueue.failedItems,
                onRetryItem = onRetryFailedQobuzTrack,
                onFallbackToYouTube = onFallbackQobuzTrackToYouTube,
                onDismissItem = onDismissFailedQobuzTrack,
            )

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
                    onRemove = { onCancelEntry(entry) },
                    onRetryFailed = { onRetryFailedEntry(entry) },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                )
            }
        } else {
            if (!nothingListed) {
                item(key = "downloaded_summary", contentType = CONTENT_TYPE_STATUS_BAR) {
                    DownloadedSummaryHeader(
                        summary = remember(sections, qobuzItems) { downloadedSummaryOf(sections, qobuzItems) },
                        onPlayAll = onPlayAll,
                        onShuffleAll = onShuffleAll,
                        fallbackUpgradeCount = fallbackUpgradeCount,
                        onUpgradeFallbackToFlac = onUpgradeFallbackToFlac,
                        onCleanOrphans = onCleanOrphans,
                        isAuditingOrphans = isAuditingOrphans,
                        modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                    )
                }
            }
            item(key = "format_chips", contentType = CONTENT_TYPE_FORMAT_CHIPS) {
                DownloadFormatChips(
                    selected = formatFilter,
                    onSelect = onSelectFormat,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                )
            }
            if (nothingListed) {
                item(key = "nothing_in_format") {
                    EmptyPlaceholder(
                        icon = R.drawable.offline,
                        text = stringResource(R.string.no_matching_downloads),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            qobuzDownloadSection(
                items = qobuzItems,
                albumGroups = qobuzAlbumGroups,
                groupMode = qobuzGroupMode,
                expandedAlbumKeys = expandedQobuzAlbums,
                onToggleGroupMode = onToggleQobuzGroupMode,
                onToggleExpandAlbum = { key ->
                    expandedQobuzAlbums =
                        if (key in expandedQobuzAlbums) expandedQobuzAlbums - key else expandedQobuzAlbums + key
                },
                onPlayAlbum = onPlayQobuzAlbum,
                onPlay = onPlayQobuz,
                onPlayNext = onPlayQobuzNext,
                onAddToQueue = onAddQobuzToQueue,
                onAddToPlaylist = onAddQobuzToPlaylist,
                onGoToAlbum = onGoToQobuzAlbum,
                onGoToArtist = onGoToQobuzArtist,
                onShare = onShareQobuz,
                onShowDetails = onShowQobuzDetails,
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
                        modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                    )
                }

                item(key = "header_gap:${section.mediaType}") {
                    Spacer(Modifier.height(6.dp))
                }

                val entries = section.entries
                val hasExpandedChildren =
                    expandedItemIds.isNotEmpty() &&
                        entries.any { it.id in expandedItemIds && it.children.isNotEmpty() }
                if (!hasExpandedChildren) {
                    // Caminho rápido para listas grandes (troca de filtro Todos/FLAC/MP3/YouTube a 120 Hz):
                    // um único intervalo LazyColumn e sem animateItem em massa na UI thread.
                    itemsIndexed(
                        items = entries,
                        key = { _, entry -> entry.id },
                        contentType = { _, _ -> CONTENT_TYPE_DOWNLOAD_ENTRY },
                    ) { entryIndex, entry ->
                        DownloadEntry(
                            entry = entry,
                            inProgress = false,
                            shape = segmentedSettingsItemShape(entryIndex, entries.size),
                            position = yumaSegmentPosition(entryIndex, entries.size),
                            onOpen = { onOpenEntry(entry) },
                            onPause = { onPauseEntry(entry) },
                            onResume = { onResumeEntry(entry) },
                            onRemove = { onRequestRemoveEntry(entry) },
                            isExpanded = false,
                            onExpandToggle = {
                                if (entry.children.isNotEmpty()) {
                                    expandedItemIds = expandedItemIds + entry.id
                                }
                            },
                            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                        )
                    }
                } else {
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
                                modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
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
                                        modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                                    )
                                }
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