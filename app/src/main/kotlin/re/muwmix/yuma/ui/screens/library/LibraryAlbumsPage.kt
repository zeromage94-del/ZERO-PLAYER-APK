/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AlbumFilter
import re.muwmix.yuma.constants.AlbumFilterKey
import re.muwmix.yuma.constants.AlbumSortDescendingKey
import re.muwmix.yuma.constants.AlbumSortType
import re.muwmix.yuma.constants.AlbumSortTypeKey
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.LibraryGridViewKey
import re.muwmix.yuma.constants.YtmSyncKey
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/** Página "Álbuns": os salvos, ou só os baixados por inteiro. */
@Composable
internal fun LibraryAlbumsPage(
    navController: NavController,
    query: String,
    scrollSignal: Int,
    viewModel: LibraryAlbumsViewModel = hiltViewModel(),
) {
    val actions = rememberLibraryActions(navController)
    val nowPlaying = rememberLibraryNowPlaying()
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollSignal, gridState)

    var filter by rememberEnumPreference(AlbumFilterKey, AlbumFilter.LIKED)
    var sortType by rememberEnumPreference(AlbumSortTypeKey, AlbumSortType.CREATE_DATE)
    var isDescending by rememberPreference(AlbumSortDescendingKey, true)
    var isGridView by rememberPreference(LibraryGridViewKey, false)
    val hideExplicit by rememberPreference(HideExplicitKey, defaultValue = false)
    val (ytmSync) = rememberPreference(YtmSyncKey, true)
    LaunchedEffect(Unit) {
        if (ytmSync) withContext(Dispatchers.IO) { viewModel.sync() }
    }

    val albums by viewModel.allAlbums.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val shown =
        remember(albums, hideExplicit, query) {
            albums
                .filter { album ->
                    !(hideExplicit && album.album.explicit) &&
                        (
                            matchesPlaylistQuery(album.album.title, query) ||
                                album.artists.any { matchesPlaylistQuery(it.name, query) }
                        )
                }.map(LibraryEntry::SavedAlbum)
        }
    val isDownloadedOnly = filter == AlbumFilter.DOWNLOADED_FULL
    val downloadedLabel = stringResource(R.string.filter_downloaded)

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = viewModel::sync,
        modifier = Modifier.fillMaxSize(),
    ) {
        LibraryGrid(isGridView = isGridView, state = gridState) { layout ->
            wideItem("library_controls", layout) {
                LibraryControls(
                    sortLabel = sortType.label(),
                    options =
                        AlbumSortType.entries.map { option ->
                            LibrarySortOption(option.label(), option == sortType) {
                                sortType = option
                                if (option == AlbumSortType.NAME) isDescending = false
                            }
                        },
                    margin = layout.margin,
                ) {
                    LibraryToolButton(
                        iconRes = R.drawable.offline,
                        label = downloadedLabel,
                        onClick = { filter = if (isDownloadedOnly) AlbumFilter.LIKED else AlbumFilter.DOWNLOADED_FULL },
                        isOn = isDownloadedOnly,
                    )
                    LibrarySortDirectionButton(isDescending) { isDescending = it }
                    LibraryViewModeButton(isGridView) { isGridView = it }
                }
            }
            items(shown, key = { it.key }, contentType = { "library_entry" }) { entry ->
                LibraryEntryItem(entry, layout, nowPlaying, actions)
            }
            if (shown.isEmpty()) {
                emptyItem(
                    layout = layout,
                    query = query,
                    iconRes = R.drawable.album,
                    titleRes = if (isDownloadedOnly) R.string.library_albums_downloaded_empty_title else R.string.library_albums_empty_title,
                    detailRes = if (isDownloadedOnly) R.string.library_albums_downloaded_empty_detail else R.string.library_albums_empty_detail,
                )
            }
        }
    }
}

@Composable
private fun AlbumSortType.label(): String =
    stringResource(
        when (this) {
            AlbumSortType.CREATE_DATE -> R.string.recently_added
            AlbumSortType.NAME -> R.string.sort_by_name
            AlbumSortType.ARTIST -> R.string.sort_artist
            AlbumSortType.YEAR -> R.string.year_sort
            AlbumSortType.SONG_COUNT -> R.string.tracks_count_label
            AlbumSortType.LENGTH -> R.string.duration_sort
            AlbumSortType.PLAY_TIME -> R.string.most_played_sort
        },
    )
