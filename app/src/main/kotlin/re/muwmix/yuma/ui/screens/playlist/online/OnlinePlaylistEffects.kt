/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun OnlinePlaylistContinuationEffect(
    lazyListState: LazyListState,
    songsCount: Int,
    onLoadMore: () -> Unit,
) {
    val currentSongsCount by rememberUpdatedState(songsCount)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(lazyListState) {
        snapshotFlow {
            lazyListState.layoutInfo.visibleItemsInfo
                .lastOrNull()
                ?.index to currentSongsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, count) ->
                if (
                    count >= 5 &&
                    lastVisibleIndex != null &&
                    lastVisibleIndex >= count - 5
                ) {
                    currentOnLoadMore()
                }
            }
    }
}
