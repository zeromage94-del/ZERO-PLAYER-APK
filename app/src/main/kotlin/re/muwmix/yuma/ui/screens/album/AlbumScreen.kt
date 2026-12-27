/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.db.entities.AlbumWithSongs
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SelectionSongMenu
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.menu.YouTubeAlbumMenu
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.album.AlbumViewModel
import re.muwmix.yuma.ui.screens.album.albumOtherVersionsSection
import re.muwmix.yuma.ui.screens.album.albumSongsSection
import re.muwmix.yuma.ui.screens.album.albumStatePlaceholders
import re.muwmix.yuma.ui.screens.album.rememberAlbumActions
import re.muwmix.yuma.ui.screens.album.rememberAlbumSelectionState
import re.muwmix.yuma.ui.screens.album.rememberAlbumUiState
import re.muwmix.yuma.ui.screens.collection.CollectionAuthor
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.CollectionLikeButton
import re.muwmix.yuma.ui.screens.collection.CollectionSelection
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.quality
import re.muwmix.yuma.ui.screens.collection.rememberCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.albumDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.sendRemoveDownloads
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun AlbumScreen(
    navController: NavController,
    viewModel: AlbumViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val scope = rememberCoroutineScope()

    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val albumWithSongs by viewModel.albumWithSongs.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val otherVersions by viewModel.otherVersions.collectAsStateWithLifecycle()
    val hideExplicit by rememberPreference(key = HideExplicitKey, defaultValue = false)
    val lazyListState = rememberLazyListState()
    val screenUiState = rememberAlbumUiState(albumWithSongs, uiState, otherVersions)
    val selectionState = rememberAlbumSelectionState(screenUiState.albumWithSongs, hideExplicit)
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { PlaylistDownloadCoordinator.ensureLoaded(context) }

    val actions =
        rememberAlbumActions(
            albumWithSongs = screenUiState.albumWithSongs,
            playerConnection = playerConnection,
            database = database,
            menuState = menuState,
            navController = navController,
            context = context,
            downloadLauncher = downloadLauncher,
            coroutineScope = scope,
            onRequestRemoveDownloads = { ids -> pendingRemoveIds = ids },
        )

    val currentAlbumWithSongs = screenUiState.albumWithSongs?.takeIf { it.songs.isNotEmpty() }
    val isLoading =
        currentAlbumWithSongs == null &&
            (screenUiState.uiState == AlbumUiState.Loading || screenUiState.uiState == AlbumUiState.Content)
    val fallbackCover = remember(viewModel.albumId) { containerTransformCover("album-${viewModel.albumId}") }
    val title = screenUiState.albumWithSongs?.album?.title.orEmpty()

    ZeroCollectionScreen(
        title = title.ifEmpty { stringResource(R.string.library_entry_album) },
        cover = currentAlbumWithSongs?.album?.thumbnailUrl ?: fallbackCover,
        listState = lazyListState,
        isHeaderShown = currentAlbumWithSongs != null || isLoading,
        itemsBeforeTracks = 1,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = title,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
                selection =
                    if (selectionState.selection) {
                        CollectionSelection(
                            count = selectionState.selectedCount,
                            isAllSelected = selectionState.selectedCount == selectionState.wrappedSongs.size,
                            onClose = selectionState::clearSelection,
                            onToggleAll = selectionState::toggleSelectAll,
                            onMenu = {
                                menuState.show {
                                    SelectionSongMenu(
                                        songSelection = selectionState.wrappedSongs.filter { it.isSelected }.map { it.item },
                                        onDismiss = menuState::dismiss,
                                        clearAction = selectionState::clearSelection,
                                    )
                                }
                            },
                        )
                    } else {
                        null
                    },
                actions = {
                    if (currentAlbumWithSongs != null) {
                        CollectionLikeButton(
                            isLiked = currentAlbumWithSongs.album.bookmarkedAt != null,
                            onClick = actions.onLike,
                        )
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, actions.onMenu)
                    }
                },
            )
        },
    ) {
        if (currentAlbumWithSongs != null) {
            item(key = ALBUM_KEY_HEADER, contentType = CONTENT_TYPE_ALBUM_HEADER) {
                AlbumHeader(
                    albumWithSongs = currentAlbumWithSongs,
                    songCount = selectionState.wrappedSongs.size,
                    actions = actions,
                    onArtistClick = { artistId -> navController.navigate("artist/$artistId") },
                )
            }

            albumSongsSection(
                wrappedSongs = selectionState.wrappedSongs,
                selection = selectionState.selection,
                onSelectionChange = { selectionState.selection = it },
                activeMediaId = mediaMetadata?.id,
                isPlaying = isPlaying,
                onSongClick = actions.onSongClick,
                onTogglePlayPause = { playerConnection.player.togglePlayPause() },
                onSongMenu = { song ->
                    menuState.show {
                        SongMenu(
                            originalSong = song,
                            navController = navController,
                            onDismiss = menuState::dismiss,
                        )
                    }
                },
            )

            albumOtherVersionsSection(
                otherVersions = screenUiState.otherVersions,
                activeAlbumId = mediaMetadata?.album?.id,
                isPlaying = isPlaying,
                coroutineScope = scope,
                onAlbumClick = { albumId -> navController.navigate("album/$albumId") },
                onAlbumLongClick = { albumItem ->
                    menuState.show {
                        YouTubeAlbumMenu(
                            albumItem = albumItem,
                            navController = navController,
                            onDismiss = menuState::dismiss,
                        )
                    }
                },
            )
        } else {
            albumStatePlaceholders(
                uiState = screenUiState.uiState,
                topPadding = 16.dp,
                onRetry = { viewModel.retry() },
            )
        }
    }

    PlaylistDownloadLauncherDialogs(downloadLauncher)
    pendingRemoveIds?.let { ids ->
        ConfirmRemoveCollectionDownloadsDialog(
            trackCount = ids.size,
            onConfirm = {
                pendingRemoveIds = null
                sendRemoveDownloads(context = context, songIds = ids)
            },
            onDismiss = { pendingRemoveIds = null },
        )
    }
}

@Composable
private fun AlbumHeader(
    albumWithSongs: AlbumWithSongs,
    songCount: Int,
    actions: AlbumActions,
    onArtistClick: (String) -> Unit,
) {
    val album = albumWithSongs.album
    val songIds = remember(albumWithSongs.songs) { albumWithSongs.songs.map { it.id } }
    val tracks = remember(albumWithSongs.songs) { albumWithSongs.songs.map { it.toCollectionTrack() } }
    CollectionHeaderWithDownload(
        jobId = albumDownloadJobId(album.id),
        tracks = tracks,
        downloadOf = { queue, files -> rememberCollectionDownload(songIds, queue, files) },
        onResume = null,
    ) { download, quality ->
        ZeroCollectionHeader(
            title = album.title,
            metadata =
                joinByBullet(
                    stringResource(R.string.library_entry_album),
                    album.year?.toString(),
                    pluralStringResource(R.plurals.n_song, songCount, songCount),
                    collectionDuration(albumWithSongs.songs.sumOf { it.song.duration.coerceAtLeast(0) }),
                ),
            covers = listOfNotNull(album.thumbnailUrl?.takeIf(String::isNotBlank)),
            iconRes = R.drawable.album,
            authors = albumWithSongs.artists.map { artist -> CollectionAuthor(artist.name) { onArtistClick(artist.id) } },
            quality = quality,
            onPlay = actions.onPlay,
            onShuffle = actions.onShuffle,
            download = download,
            onDownload = { actions.onDownload(download) },
        )
    }
}
