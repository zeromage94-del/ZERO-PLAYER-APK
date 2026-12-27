/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import re.muwmix.yuma.db.entities.AlbumWithSongs
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.ui.screens.album.AlbumUiState
import re.muwmix.yuma.ui.utils.ItemWrapper

@Immutable
data class AlbumScreenUiState(
    val albumWithSongs: AlbumWithSongs? = null,
    val uiState: AlbumUiState = AlbumUiState.Loading,
    val otherVersions: List<AlbumItem> = emptyList(),
)
@Composable
fun rememberAlbumUiState(
    albumWithSongs: AlbumWithSongs?,
    uiState: AlbumUiState,
    otherVersions: List<AlbumItem>,
): AlbumScreenUiState {
    return remember(albumWithSongs, uiState, otherVersions) {
        AlbumScreenUiState(
            albumWithSongs = albumWithSongs,
            uiState = uiState,
            otherVersions = otherVersions,
        )
    }
}
@Stable
class AlbumSelectionState(
    selectionState: MutableState<Boolean>,
    val wrappedSongs: SnapshotStateList<WrappedSong>,
) {
    var selection by selectionState

    val selectedCount: Int
        get() = wrappedSongs.count { it.isSelected }

    fun toggleSelectAll() {
        val count = selectedCount
        if (count == wrappedSongs.size) {
            wrappedSongs.forEach { it.isSelected = false }
        } else {
            wrappedSongs.forEach { it.isSelected = true }
        }
    }

    fun clearSelection() {
        selection = false
    }
}
@Composable
fun rememberAlbumSelectionState(
    albumWithSongs: AlbumWithSongs?,
    hideExplicit: Boolean,
): AlbumSelectionState {
    val wrappedSongs =
        remember(albumWithSongs, hideExplicit) {
            val filteredSongs =
                if (hideExplicit) {
                    albumWithSongs?.songs?.filter { !it.song.explicit } ?: emptyList()
                } else {
                    albumWithSongs?.songs ?: emptyList()
                }
            filteredSongs.map { item -> ItemWrapper(item) }.toMutableStateList()
        }

    val selectionState = remember { mutableStateOf(false) }

    if (selectionState.value) {
        BackHandler {
            selectionState.value = false
        }
    }

    return remember(wrappedSongs) {
        AlbumSelectionState(
            selectionState = selectionState,
            wrappedSongs = wrappedSongs,
        )
    }
}
