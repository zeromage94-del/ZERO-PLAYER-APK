/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.history

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.HistoryPage
import re.muwmix.yuma.ui.component.NavigationTitle
import re.muwmix.yuma.ui.component.SwipeToSongBox
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.screens.history.RemoteHistoryUiState
import re.muwmix.yuma.utils.rememberPreference

@Composable
internal fun RemoteHistoryFeed(
    listState: LazyListState,
    topPadding: Dp,
    headerContent: @Composable () -> Unit,
    remoteHistoryState: RemoteHistoryUiState,
    filteredSections: List<HistoryPage.HistorySection>,
    isPlaying: Boolean,
    activeMediaId: String?,
    navController: NavController,
    onRetry: () -> Unit,
    onSongMenu: (SongItem) -> Unit,
    onSongClick: (SongItem) -> Unit,
) {
    val swipeEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)
    LazyColumn(
        state = listState,
        modifier =
            Modifier
                .fillMaxSize()
                .padding(top = topPadding)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                ),
        contentPadding = PaddingValues(bottom = 112.dp),
    ) {
        item("history_header_spacer") {
            Spacer(modifier = Modifier.height(8.dp))
        }
        item("history_overview") {
            headerContent()
        }

        when (remoteHistoryState) {
            RemoteHistoryUiState.Loading -> {
                item("remote_history_loading") {
                    ZeroStatePanel(
                        title = stringResource(R.string.history_remote_loading),
                        iconRes = R.drawable.history,
                        message = stringResource(R.string.history_remote_summary),
                        kind = ZeroStateKind.Loading,
                    )
                }
            }

            RemoteHistoryUiState.Empty -> {
                item("remote_history_empty") {
                    ZeroStatePanel(
                        title = stringResource(R.string.history_remote_empty_title),
                        iconRes = R.drawable.history,
                        message = stringResource(R.string.history_remote_empty_desc),
                    )
                }
            }

            RemoteHistoryUiState.Error -> {
                item("remote_history_error") {
                    ZeroStatePanel(
                        title = stringResource(R.string.history_remote_error_title),
                        iconRes = R.drawable.error,
                        message = stringResource(R.string.history_remote_error_desc),
                        kind = ZeroStateKind.Error,
                        action = ZeroStateAction(stringResource(R.string.retry), onClick = onRetry),
                    )
                }
            }

            is RemoteHistoryUiState.Success -> {
                if (filteredSections.isEmpty()) {
                    item("remote_history_search_empty") {
                        ZeroStatePanel(
                            title = stringResource(R.string.history_no_results_title),
                            iconRes = R.drawable.search_off,
                            message = stringResource(R.string.history_no_results_desc),
                        )
                    }
                } else {
                    filteredSections.forEach { section ->
                        stickyHeader(key = "header_${section.title}") {
                            NavigationTitle(
                                title = section.title,
                                modifier = Modifier.fillMaxWidth().hideRowsBehind(),
                            )
                        }

                        itemsIndexed(
                            items = section.songs,
                            key = { index, song -> "${section.title}_${song.id}_$index" },
                            contentType = { _, _ -> "remote_history_song" },
                        ) { index, song ->
                            @Composable
                            fun rowContent(rowModifier: Modifier) {
                                YumaTrackRow(
                                    title = song.title,
                                    subtitle = song.artists.joinToString { it.name },
                                    thumbnailUrl = song.thumbnail,
                                    durationMs = (song.duration ?: 0) * 1000L,
                                    album = song.album?.name,
                                    isExplicit = song.explicit,
                                    onClick = { onSongClick(song) },
                                    onLongClick = { onSongMenu(song) },
                                    onMenuClick = { onSongMenu(song) },
                                    isActive = song.id == activeMediaId,
                                    isPlaying = isPlaying,
                                    modifier = rowModifier,
                                )
                            }

                            if (swipeEnabled) {
                                SwipeToSongBox(
                                    mediaItem = song.toMediaItem(),
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .animateItem(),
                                ) {
                                    rowContent(Modifier)
                                }
                            } else {
                                rowContent(
                                    Modifier
                                        .fillMaxWidth()
                                        .animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
