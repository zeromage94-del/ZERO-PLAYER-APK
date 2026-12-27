/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistSong
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.menu.CollectionMenuAction
import re.muwmix.yuma.ui.menu.PlaylistMenu
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.CollectionSelection
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.rememberCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.utils.joinByBullet

@Composable
internal fun LocalPlaylistHeader(
    playlist: Playlist,
    songs: List<PlaylistSong>,
    jobId: String,
    actions: LocalPlaylistActions,
    onResume: ((PlaylistDownloadFormat) -> Unit)?,
) {
    val songIds = remember(songs) { songs.map { it.song.id } }
    val tracks = remember(songs) { songs.map { it.song.toCollectionTrack() } }
    // Uma playlist da conta ainda não sincronizada só sabe quantas músicas existem lá.
    val songCount = if (playlist.songCount == 0) playlist.playlist.remoteSongCount ?: 0 else playlist.songCount
    val hasSongs = playlist.songCount > 0
    CollectionHeaderWithDownload(
        jobId = jobId,
        tracks = tracks,
        downloadOf = { queue, files -> rememberCollectionDownload(songIds, queue, files) },
        onResume = onResume,
    ) { download, quality ->
        ZeroCollectionHeader(
            title = playlist.playlist.name,
            metadata =
                joinByBullet(
                    stringResource(R.string.library_entry_playlist),
                    pluralStringResource(R.plurals.n_song, songCount, songCount),
                    collectionDuration(songs.sumOf { it.song.song.duration.coerceAtLeast(0) }),
                ),
            covers = playlist.thumbnails,
            quality = quality,
            onPlay = actions.onPlay.takeIf { hasSongs },
            onShuffle = actions.onShuffle.takeIf { hasSongs },
            download = download.takeIf { hasSongs },
            onDownload = { actions.onDownload(download) },
        )
    }
}

internal fun localPlaylistSelection(
    searchState: LocalPlaylistSearchState,
    playlist: Playlist?,
    menuState: MenuState,
): CollectionSelection {
    val isAllSelected = searchState.selectedPlaylistSongs.size == searchState.filteredSongs.size
    return CollectionSelection(
        count = searchState.selectedPlaylistSongs.size,
        isAllSelected = isAllSelected,
        onClose = { searchState.selection = false },
        onToggleAll = { searchState.selectedSongMapIds = if (isAllSelected) emptySet() else searchState.visibleSongMapIds },
        onMenu = {
            showLocalPlaylistSelectionMenu(
                menuState = menuState,
                selectedPlaylistSongs = searchState.selectedPlaylistSongs,
                browseId = playlist?.playlist?.browseId,
                onClearSelection = {
                    searchState.selection = false
                    searchState.selectedSongMapIds = emptySet()
                },
            )
        },
    )
}

/** O mesmo menu da biblioteca, com o que só faz sentido dentro da playlist: trocar a capa ou buscar a lista de novo. */
@Composable
internal fun LocalPlaylistMenu(
    playlist: Playlist,
    coroutineScope: CoroutineScope,
    onDismiss: () -> Unit,
    onPickCover: () -> Unit,
    onSync: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onDeleted: () -> Unit,
) {
    fun action(
        label: String,
        iconRes: Int,
        onClick: () -> Unit,
    ) = CollectionMenuAction(label, iconRes) {
        onDismiss()
        onClick()
    }
    PlaylistMenu(
        playlist = playlist,
        coroutineScope = coroutineScope,
        onDismiss = onDismiss,
        onOpenPlaylist = onOpenPlaylist,
        extraActions =
            listOfNotNull(
                action(stringResource(R.string.change_playlist_cover), R.drawable.image, onPickCover)
                    .takeIf { playlist.playlist.isEditable },
                action(stringResource(R.string.refresh), R.drawable.sync, onSync)
                    .takeIf { !playlist.playlist.isEditable && playlist.playlist.browseId != null },
            ),
        onDeleted = onDeleted,
    )
}
