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
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.menu.SelectionMediaMetadataMenu
import re.muwmix.yuma.ui.screens.collection.CollectionAuthor
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.CollectionSelection
import re.muwmix.yuma.ui.screens.collection.NewTracksNotice
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.rememberCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.ui.screens.playlist.download.youtubePlaylistDownloadJobId
import re.muwmix.yuma.utils.joinByBullet

@Composable
internal fun OnlinePlaylistHeader(
    playlist: PlaylistItem,
    songs: List<SongItem>,
    isFullyLoaded: Boolean,
    newTracksCount: Int,
    actions: OnlinePlaylistActions,
) {
    val songIds = remember(songs) { songs.map { it.id } }
    val tracks = remember(songs) { songs.map { it.toCollectionTrack() } }
    CollectionHeaderWithDownload(
        jobId = youtubePlaylistDownloadJobId(playlist.id),
        tracks = tracks,
        downloadOf = { queue, files -> rememberCollectionDownload(songIds, queue, files) },
        onResume = null,
    ) { download, quality ->
        ZeroCollectionHeader(
            title = playlist.title,
            metadata =
                joinByBullet(
                    stringResource(R.string.library_entry_playlist),
                    playlist.songCountText ?: pluralStringResource(R.plurals.n_song, songs.size, songs.size).takeIf { isFullyLoaded && songs.isNotEmpty() },
                    // Com páginas por carregar, a soma seria menor que a duração de verdade.
                    collectionDuration(songs.sumOf { it.duration ?: 0 }).takeIf { isFullyLoaded },
                ),
            covers = listOfNotNull(playlist.thumbnail?.takeIf(String::isNotBlank)),
            authors =
                listOfNotNull(
                    playlist.author?.let { author ->
                        CollectionAuthor(author.name, onClick = author.id?.let { id -> { actions.onArtistClick(id) } })
                    },
                ),
            // O selo e a marca de baixada só valem para a playlist inteira.
            quality = quality.takeIf { isFullyLoaded },
            description = playlist.description,
            onPlay = actions.onPlay.takeIf { playlist.playEndpoint != null || songs.isNotEmpty() },
            onShuffle = actions.onShuffle.takeIf { playlist.shuffleEndpoint != null || songs.isNotEmpty() },
            download = download.takeIf { songs.isNotEmpty() },
            onDownload = { actions.onDownload(download) },
            notice =
                if (newTracksCount > 0 && download == CollectionDownload.Available) {
                    { NewTracksNotice(newTracksCount, onClick = { actions.onDownload(download) }) }
                } else {
                    null
                },
        )
    }
}

internal fun onlinePlaylistSelection(
    searchState: OnlinePlaylistSearchState,
    playlist: PlaylistItem?,
    menuState: MenuState,
) = CollectionSelection(
    count = searchState.selectedSongsCount,
    isAllSelected = searchState.selectedSongsCount == searchState.wrappedSongs.size,
    onClose = { searchState.selection = false },
    onToggleAll = searchState::toggleSelectAll,
    onMenu = {
        menuState.show {
            SelectionMediaMetadataMenu(
                songSelection =
                    searchState.wrappedSongs
                        .filter { it.isSelected }
                        .mapNotNull {
                            it.item.second
                                .toMediaItem()
                                .metadata
                        },
                onDismiss = menuState::dismiss,
                clearAction = { searchState.selection = false },
                currentItems = emptyList(),
                likeSourceHint = LikeSource.SPOTIFY.takeIf { playlist?.id?.startsWith("spotify:") == true },
            )
        }
    },
)
