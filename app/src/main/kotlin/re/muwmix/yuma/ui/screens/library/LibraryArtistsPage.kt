/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.ArtistFilter
import re.muwmix.yuma.constants.ArtistFilterKey
import re.muwmix.yuma.constants.ArtistSortDescendingKey
import re.muwmix.yuma.constants.ArtistSortType
import re.muwmix.yuma.constants.ArtistSortTypeKey
import re.muwmix.yuma.constants.LibraryGridViewKey
import re.muwmix.yuma.constants.YtmSyncKey
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/** Página "Artistas": os seguidos, ou todos os que têm música na biblioteca. */
@Composable
internal fun LibraryArtistsPage(
    navController: NavController,
    query: String,
    scrollSignal: Int,
    viewModel: LibraryArtistsViewModel = hiltViewModel(),
) {
    val actions = rememberLibraryActions(navController)
    val nowPlaying = rememberLibraryNowPlaying()
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollSignal, gridState)

    var filter by rememberEnumPreference(ArtistFilterKey, ArtistFilter.LIKED)
    var sortType by rememberEnumPreference(ArtistSortTypeKey, ArtistSortType.CREATE_DATE)
    var isDescending by rememberPreference(ArtistSortDescendingKey, true)
    var isGridView by rememberPreference(LibraryGridViewKey, false)
    val (ytmSync) = rememberPreference(YtmSyncKey, true)
    LaunchedEffect(Unit) {
        if (ytmSync) withContext(Dispatchers.IO) { viewModel.sync() }
    }

    val artists by viewModel.allArtists.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val shown =
        remember(artists, query) {
            artists.filter { matchesPlaylistQuery(it.artist.name, query) }.map(LibraryEntry::FollowedArtist)
        }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = viewModel::sync,
        modifier = Modifier.fillMaxSize(),
    ) {
        LibraryGrid(isGridView = isGridView, state = gridState) { layout ->
            wideItem("library_chips", layout) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = layout.margin),
                ) {
                    YumaChip(
                        label = stringResource(R.string.library_artists_followed),
                        selected = filter == ArtistFilter.LIKED,
                        onClick = { filter = ArtistFilter.LIKED },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                    YumaChip(
                        label = stringResource(R.string.library_filter_all),
                        selected = filter == ArtistFilter.LIBRARY,
                        onClick = { filter = ArtistFilter.LIBRARY },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
            }
            wideItem("library_controls", layout) {
                LibraryControls(
                    sortLabel = sortType.label(),
                    options =
                        ArtistSortType.entries.map { option ->
                            LibrarySortOption(option.label(), option == sortType) {
                                sortType = option
                                if (option == ArtistSortType.NAME) isDescending = false
                            }
                        },
                    margin = layout.margin,
                ) {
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
                    iconRes = R.drawable.person,
                    titleRes = R.string.library_artists_empty_title,
                    detailRes = R.string.library_artists_empty_detail,
                )
            }
        }
    }
}

@Composable
private fun ArtistSortType.label(): String =
    stringResource(
        when (this) {
            ArtistSortType.CREATE_DATE -> R.string.recently_added
            ArtistSortType.NAME -> R.string.sort_by_name
            ArtistSortType.SONG_COUNT -> R.string.tracks_count_label
            ArtistSortType.PLAY_TIME -> R.string.play_time
        },
    )
