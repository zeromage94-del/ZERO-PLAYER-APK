/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.screens.library.LibraryControls
import re.muwmix.yuma.ui.screens.library.LibraryGrid
import re.muwmix.yuma.ui.screens.library.LibraryLayout
import re.muwmix.yuma.ui.screens.library.LibraryRow
import re.muwmix.yuma.ui.screens.library.LibrarySectionTitle
import re.muwmix.yuma.ui.screens.library.LibrarySortOption
import re.muwmix.yuma.ui.screens.library.LibraryToolButton
import re.muwmix.yuma.ui.screens.library.rememberLibraryNowPlaying
import re.muwmix.yuma.ui.screens.library.wideItem
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.viewmodels.DownloadFormatFilter
import re.muwmix.yuma.viewmodels.DownloadLibraryScreenState
import re.muwmix.yuma.viewmodels.DownloadLibrarySort
import re.muwmix.yuma.viewmodels.DownloadLibrarySortField
import re.muwmix.yuma.viewmodels.DownloadLibrarySortOrder
import re.muwmix.yuma.viewmodels.DownloadLibraryViewModel
import re.muwmix.yuma.viewmodels.DownloadedItem
import re.muwmix.yuma.viewmodels.QobuzAlbumGroup
import re.muwmix.yuma.viewmodels.QobuzGroupMode
import re.muwmix.yuma.viewmodels.downloadedSummaryOf

/** Quantas linhas da fila aparecem antes de "Mostrar todas", para "Baixadas" não ficar longe. */
private const val COLLAPSED_QUEUE_SIZE = 4

/** Tudo de Downloads numa lista só: espaço usado, o que baixa agora e o que já está no aparelho. */
@Composable
internal fun DownloadList(
    state: DownloadLibraryScreenState,
    gridState: LazyGridState,
    viewModel: DownloadLibraryViewModel,
    actions: DownloadItemActions,
    onUpgradeToFlac: () -> Unit,
    upgradeCount: Int,
) {
    val library = (state as? DownloadLibraryScreenState.Success)?.library
    val progressSections = library?.progressSections.orEmpty()
    val items by viewModel.downloadedItems.collectAsStateWithLifecycle()
    val files by viewModel.qobuzDownloads.collectAsStateWithLifecycle()
    val albumGroups by viewModel.qobuzAlbumGroups.collectAsStateWithLifecycle()
    val groupMode by viewModel.qobuzGroupMode.collectAsStateWithLifecycle()
    val queue by viewModel.qobuzQueue.collectAsStateWithLifecycle()
    val queueCovers by viewModel.queueCovers.collectAsStateWithLifecycle()
    val batch by viewModel.batch.collectAsStateWithLifecycle()
    val notMetRequirements by viewModel.notMetRequirements.collectAsStateWithLifecycle()
    val formatFilter by viewModel.formatFilter.collectAsStateWithLifecycle()
    val youtubeQualities by viewModel.youtubeQualities.collectAsStateWithLifecycle()
    val fallbackIds by viewModel.fallbackBadgeIds.collectAsStateWithLifecycle()
    val nowPlaying = rememberLibraryNowPlaying()

    val activeDownloads = remember(queue, progressSections) { activeDownloadsOf(queue, progressSections) }
    val failedSongIds = remember(progressSections) { failedSongIdsOf(progressSections) }
    val summary = remember(library, files) { downloadedSummaryOf(library?.downloadedSections.orEmpty(), files) }
    val freeBytes = rememberFreeBytes(summary.sizeBytes)
    var isQueueExpanded by rememberSaveable { mutableStateOf(false) }
    var expandedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val isFiltering = state.query.isNotBlank() || formatFilter != DownloadFormatFilter.ALL
    val isGrouped = groupMode == QobuzGroupMode.ALBUMS

    fun toggle(key: String) {
        expandedKeys = if (key in expandedKeys) expandedKeys - key else expandedKeys + key
    }

    LibraryGrid(isGridView = false, state = gridState) { layout ->
        // Sempre a primeira: a lista se prende ao item do topo pela chave, e o que entra acima dele (o cartão ao
        // limpar um filtro, a fila ao começar um download) ficaria escondido.
        wideItem("top", layout) { Spacer(Modifier.height(4.dp)) }
        if (summary.songCount > 0 && !isFiltering) {
            wideItem("usage", layout) { DownloadUsageCard(summary, freeBytes, layout.margin) }
        }

        // Com a busca aberta a fila sai da frente: quem procura quer o que já baixou.
        if (activeDownloads.isNotEmpty() && !isFiltering) {
            val youtubeEntries = progressSections.flatMap { it.entries }
            val hasPending = queue.count > 0 || youtubeEntries.any { !it.failed }
            val isPaused =
                hasPending &&
                    (queue.count == 0 || queue.isPaused) &&
                    youtubeEntries.filterNot { it.failed }.all { it.paused }
            wideItem("active_title", layout) {
                LibrarySectionTitle(
                    title = stringResource(if (hasPending) R.string.downloads_now_title else R.string.downloads_failed_title),
                    margin = layout.margin,
                    modifier = Modifier.padding(top = 16.dp),
                    trailing = {
                        if (hasPending) {
                            BatchAction(
                                labelRes = if (isPaused) R.string.resume_download else R.string.downloads_pause_all,
                                onClick = { if (isPaused) viewModel.resumeAll() else viewModel.pauseAll() },
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    },
                )
            }
            wideItem("active_status", layout) {
                DownloadBatchStatus(
                    batch = batch,
                    queue = queue,
                    speedBytesPerSecond = queue.speedBytesPerSecond + progressSections.speed(),
                    notMetRequirements = notMetRequirements,
                    hasFailures = failedSongIds.isNotEmpty() || queue.failedCount > 0,
                    margin = layout.margin,
                    onRetryFailed = { viewModel.retryAllFailed(failedSongIds) },
                    onCancelAll = viewModel::cancelAll,
                )
            }
            val shown = if (isQueueExpanded) activeDownloads else activeDownloads.take(COLLAPSED_QUEUE_SIZE)
            items(shown, key = { it.key }, contentType = { "active" }) { active ->
                ActiveDownloadRow(active, queueCovers, layout.margin, viewModel)
            }
            if (activeDownloads.size > COLLAPSED_QUEUE_SIZE) {
                wideItem("active_more", layout) {
                    ShowMoreRow(isQueueExpanded, activeDownloads.size, layout.margin) { isQueueExpanded = !isQueueExpanded }
                }
            }
        }

        if (state is DownloadLibraryScreenState.Loading && items.isEmpty()) {
            wideItem("loading", layout) {
                ShimmerHost { repeat(6) { ListItemPlaceHolder() } }
            }
        } else if (items.isEmpty() && !isFiltering) {
            wideItem("empty", layout) {
                ZeroStatePanel(
                    iconRes = R.drawable.offline,
                    title = stringResource(R.string.no_downloads),
                    message = stringResource(R.string.downloads_empty_detail),
                )
            }
        } else {
            if (!state.isSearchActive) {
                wideItem("downloaded_title", layout) {
                    LibrarySectionTitle(
                        title = stringResource(R.string.filter_downloaded),
                        margin = layout.margin,
                        modifier = Modifier.padding(top = if (isFiltering) 0.dp else 16.dp),
                    )
                }
            }
            wideItem("downloaded_controls", layout) {
                DownloadedControls(state.sort, isGrouped, items.isNotEmpty(), layout.margin, viewModel)
            }
            wideItem("downloaded_formats", layout) {
                DownloadFormatChips(
                    selected = formatFilter,
                    onSelect = viewModel::selectFormat,
                    margin = layout.margin,
                    showMp3 = summary.mp3Count > 0,
                )
            }
            if (upgradeCount > 0 && !isFiltering) {
                wideItem("upgrade", layout) {
                    LibraryRow(
                        title = stringResource(R.string.downloads_upgrade_title),
                        subtitle = pluralStringResource(R.plurals.downloads_upgrade_detail, upgradeCount, upgradeCount),
                        margin = layout.margin,
                        onClick = onUpgradeToFlac,
                        iconRes = R.drawable.download,
                        subtitleMaxLines = 2,
                    )
                }
            }
            if (items.isEmpty()) {
                wideItem("no_match", layout) {
                    ZeroStatePanel(stringResource(R.string.no_matching_downloads), R.drawable.search_off)
                }
            }

            val row: @Composable (DownloadedItem, Boolean) -> Unit = { item, isNested ->
                DownloadedItemRow(
                    item = item,
                    quality =
                        when (item) {
                            is DownloadedItem.File -> remember(item) { item.item.audioQuality() }
                            is DownloadedItem.YouTube -> youtubeQualities[item.songId]
                        },
                    isFallback = item is DownloadedItem.YouTube && item.songId in fallbackIds,
                    isActive = item.songId == nowPlaying.songId,
                    margin = layout.margin,
                    viewModel = viewModel,
                    actions = actions,
                    isNested = isNested,
                )
            }
            if (isGrouped) {
                groupedItems(
                    albumGroups = albumGroups,
                    collections =
                        library?.downloadedSections.orEmpty()
                            .filter { it.mediaType != DownloadMediaType.SONG }
                            .flatMap { it.entries },
                    songs = items,
                    expandedKeys = expandedKeys,
                    onToggle = ::toggle,
                    layout = layout,
                    viewModel = viewModel,
                    row = row,
                )
            } else {
                items(items, key = { it.key }, contentType = { "downloaded" }) { item -> row(item, false) }
            }
        }
    }
}

/** Álbuns de arquivos, álbuns e playlists do YouTube Music e, no fim, as músicas que não estão em nenhum. */
private fun LazyGridScope.groupedItems(
    albumGroups: List<QobuzAlbumGroup>,
    collections: List<DownloadEntryUiModel>,
    songs: List<DownloadedItem>,
    expandedKeys: List<String>,
    onToggle: (String) -> Unit,
    layout: LibraryLayout,
    viewModel: DownloadLibraryViewModel,
    row: @Composable (DownloadedItem, Boolean) -> Unit,
) {
    albumGroups.forEach { group ->
        val key = "album:${group.key}"
        val isExpanded = key in expandedKeys
        item(key = key, contentType = "group") {
            FileAlbumRow(group, isExpanded, layout.margin, { onToggle(key) }, viewModel)
        }
        if (isExpanded) {
            items(group.tracks.map(DownloadedItem::File), key = { "$key/${it.key}" }, contentType = { "downloaded" }) { item ->
                row(item, true)
            }
        }
    }
    collections.forEach { entry ->
        val key = "collection:${entry.id}"
        val isExpanded = key in expandedKeys
        item(key = key, contentType = "group") {
            YouTubeCollectionRow(entry, isExpanded, layout.margin, { onToggle(key) }, viewModel)
        }
        if (isExpanded) {
            items(entry.children.map(DownloadedItem::YouTube), key = { "$key/${it.key}" }, contentType = { "downloaded" }) { item ->
                row(item, true)
            }
        }
    }
    val groupedIds = collections.flatMapTo(HashSet()) { it.songIds }
    val loose = songs.filter { it is DownloadedItem.YouTube && it.songId !in groupedIds }
    items(loose, key = { it.key }, contentType = { "downloaded" }) { item -> row(item, false) }
}

private fun List<DownloadSectionUiModel>.speed(): Long =
    // Álbuns e playlists repetem a velocidade das próprias músicas.
    firstOrNull { it.mediaType == DownloadMediaType.SONG }?.speedBytesPerSecond ?: sumOf { it.speedBytesPerSecond }

@Composable
private fun DownloadedControls(
    sort: DownloadLibrarySort,
    isGrouped: Boolean,
    hasItems: Boolean,
    margin: Dp,
    viewModel: DownloadLibraryViewModel,
) {
    LibraryControls(
        sortLabel = sort.label(),
        options =
            SortOptions.map { option ->
                LibrarySortOption(option.label(), option == sort) { viewModel.selectSort(option) }
            },
        margin = margin,
    ) {
        LibraryToolButton(
            iconRes = R.drawable.album,
            label = stringResource(if (isGrouped) R.string.downloads_group_by_tracks else R.string.downloads_group_by_albums),
            onClick = { viewModel.selectQobuzGroupMode(if (isGrouped) QobuzGroupMode.TRACKS else QobuzGroupMode.ALBUMS) },
            isOn = isGrouped,
        )
        if (hasItems) {
            LibraryToolButton(
                iconRes = R.drawable.shuffle,
                label = stringResource(R.string.shuffle),
                onClick = { viewModel.playAll(shuffle = true) },
            )
            LibraryToolButton(
                iconRes = R.drawable.play,
                label = stringResource(R.string.play_all),
                onClick = { viewModel.playAll(shuffle = false) },
                isOn = true,
            )
        }
    }
}

private val SortOptions =
    listOf(
        DownloadLibrarySort(DownloadLibrarySortField.DATE_MODIFIED, DownloadLibrarySortOrder.DESCENDING),
        DownloadLibrarySort(DownloadLibrarySortField.DATE_MODIFIED, DownloadLibrarySortOrder.ASCENDING),
        DownloadLibrarySort(DownloadLibrarySortField.NAME, DownloadLibrarySortOrder.ASCENDING),
        DownloadLibrarySort(DownloadLibrarySortField.NAME, DownloadLibrarySortOrder.DESCENDING),
    )

@Composable
private fun DownloadLibrarySort.label(): String {
    val isDescending = order == DownloadLibrarySortOrder.DESCENDING
    return stringResource(
        when (field) {
            DownloadLibrarySortField.DATE_MODIFIED ->
                if (isDescending) R.string.downloads_sort_newest else R.string.downloads_sort_oldest
            DownloadLibrarySortField.NAME -> if (isDescending) R.string.sort_z_to_a else R.string.sort_a_to_z
        },
    )
}

@Composable
private fun ShowMoreRow(isExpanded: Boolean, total: Int, margin: Dp, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .yumaClickable(onClick = onClick)
            .padding(horizontal = margin),
    ) {
        Text(
            text =
                if (isExpanded) {
                    stringResource(R.string.downloads_show_less)
                } else {
                    stringResource(R.string.downloads_show_all, total)
                },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Espaço livre na memória do aparelho, relido quando o tamanho das baixadas muda. */
@Composable
private fun rememberFreeBytes(usedBytes: Long): Long {
    val context = LocalContext.current
    val free by produceState(0L, usedBytes) {
        value = withContext(Dispatchers.IO) { runCatching { context.filesDir.usableSpace }.getOrDefault(0L) }
    }
    return free
}
