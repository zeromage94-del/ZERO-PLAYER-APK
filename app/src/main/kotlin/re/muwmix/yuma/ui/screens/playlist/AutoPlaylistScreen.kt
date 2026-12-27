/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AutoPlaylistSongSortDescendingKey
import re.muwmix.yuma.constants.AutoPlaylistSongSortType
import re.muwmix.yuma.constants.AutoPlaylistSongSortTypeKey
import re.muwmix.yuma.constants.YtmSyncKey
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SelectionSongMenu
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionSearch
import re.muwmix.yuma.ui.screens.collection.CollectionSelection
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.onCollectionDownloadClick
import re.muwmix.yuma.ui.screens.downloads.DownloadLibraryScreen
import re.muwmix.yuma.ui.screens.playlist.AutoPlaylistViewModel
import re.muwmix.yuma.ui.screens.playlist.auto.AutoPlaylistHeader
import re.muwmix.yuma.ui.screens.playlist.auto.autoPlaylistEmptyState
import re.muwmix.yuma.ui.screens.playlist.auto.autoPlaylistRuleCards
import re.muwmix.yuma.ui.screens.playlist.auto.autoPlaylistTrackRows
import re.muwmix.yuma.ui.screens.playlist.auto.rememberAutoPlaylistSearchState
import re.muwmix.yuma.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.sendRemoveDownloads
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun AutoPlaylistScreen(
    navController: NavController,
    viewModel: AutoPlaylistViewModel = hiltViewModel(),
) {
    if (viewModel.playlist == "downloaded") {
        DownloadLibraryScreen(navController = navController)
        return
    }

    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val playlist =
        if (viewModel.playlist == "liked") stringResource(R.string.liked) else stringResource(R.string.offline)

    val songsState by viewModel.likedSongs.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isLoading = songsState == null
    val songs = songsState.orEmpty()

    val (ytmSync) = rememberPreference(YtmSyncKey, true)

    val playlistId = viewModel.playlist
    val playlistType =
        when (playlistId) {
            "liked" -> PlaylistType.LIKE
            "downloaded" -> PlaylistType.DOWNLOAD
            else -> PlaylistType.OTHER
        }

    val (sortType, onSortTypeChange) =
        rememberEnumPreference(
            AutoPlaylistSongSortTypeKey,
            AutoPlaylistSongSortType.CREATE_DATE,
        )
    val (sortDescending, onSortDescendingChange) = rememberPreference(AutoPlaylistSongSortDescendingKey, true)

    val searchState = rememberAutoPlaylistSearchState(songs)
    val downloadScope = rememberCoroutineScope()
    val downloadUtil = LocalDownloadUtil.current
    val database = LocalDatabase.current
    val downloads by downloadUtil.downloads.collectAsStateWithLifecycle()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    val jobId = "auto_playlist:$playlistId"
    val seeds = { songs.mapIndexed { index, song -> DownloadTrackSeed.of(song, trackNumber = index + 1) } }

    LaunchedEffect(ytmSync, playlistType) {
        if (ytmSync && playlistType == PlaylistType.LIKE) {
            viewModel.syncLikedSongs()
        }
    }

    val mediaItems =
        remember(searchState.filteredSongs) {
            searchState.filteredSongs.map { it.item.toMediaItem() }
        }

    val onSongClick =
        remember(mediaItems, searchState.filteredSongs, playlist, playerConnection) {
            { songId: String ->
                val index = searchState.filteredSongs.indexOfFirst { it.item.id == songId }
                if (index != -1) {
                    playerConnection.playQueue(
                        ListQueue(
                            title = playlist,
                            items = mediaItems,
                            startIndex = index,
                        ),
                    )
                }
            }
        }

    val lazyListState = rememberLazyListState()
    val isHeaderShown = !searchState.isSearching
    val fallbackCover = remember(playlistId) { containerTransformCover("playlist-$playlistId") }

    fun openMenu() {
        menuState.show {
            SelectionSongMenu(
                songSelection = songs,
                onDismiss = menuState::dismiss,
                clearAction = {},
            )
        }
    }

    ZeroCollectionScreen(
        title = playlist,
        cover = songs.firstOrNull()?.song?.thumbnailUrl ?: fallbackCover,
        listState = lazyListState,
        isHeaderShown = isHeaderShown,
        itemsBeforeTracks = if (isHeaderShown) 2 else 1,
        isRefreshing = isRefreshing,
        onRefresh = viewModel::refresh,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = playlist,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
                search =
                    if (searchState.isSearching) {
                        CollectionSearch(
                            query = searchState.query.text,
                            onQueryChange = { searchState.query = TextFieldValue(it) },
                            onClose = searchState::closeSearch,
                        )
                    } else {
                        null
                    },
                selection =
                    if (searchState.selection) {
                        CollectionSelection(
                            count = searchState.selectedCount,
                            isAllSelected = searchState.selectedCount == searchState.wrappedSongs.size,
                            onClose = searchState::clearSelection,
                            onToggleAll = searchState::toggleSelectAll,
                            onMenu = {
                                menuState.show {
                                    SelectionSongMenu(
                                        songSelection = searchState.wrappedSongs.filter { it.isSelected }.map { it.item },
                                        onDismiss = menuState::dismiss,
                                        clearAction = searchState::clearSelection,
                                    )
                                }
                            },
                        )
                    } else {
                        null
                    },
                actions = {
                    if (songs.isNotEmpty()) {
                        CollectionBarButton(R.drawable.ic_search, R.string.search, searchState::openSearch)
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, ::openMenu)
                    }
                },
            )
        },
    ) {
        if (isLoading) {
            item(key = "loading") { CollectionSkeleton() }
            return@ZeroCollectionScreen
        }
        if (isHeaderShown) {
            item(key = "header", contentType = CONTENT_TYPE_HEADER) {
                AutoPlaylistHeader(
                    title = playlist,
                    songs = songs,
                    iconRes = R.drawable.favorite,
                    jobId = jobId,
                    onPlay = { playerConnection.playQueue(ListQueue(title = playlist, items = songs.map { it.toMediaItem() })) },
                    onShuffle = {
                        playerConnection.playQueue(ListQueue(title = playlist, items = songs.shuffled().map { it.toMediaItem() }))
                    },
                    onDownload = { shown ->
                        onCollectionDownloadClick(
                            context = context,
                            shown = shown,
                            songIds = songs.map { it.id },
                            downloads = downloads,
                            onConfirmRemove = { pendingRemoveIds = it },
                            onChooseFormat = {
                                downloadLauncher.open(scope = downloadScope, jobId = jobId, name = playlist, loadSeeds = { seeds() })
                            },
                        )
                    },
                    onResumeDownload =
                        songs.takeIf { it.isNotEmpty() }?.let {
                            { format ->
                                PlaylistDownloadCoordinator.startSeeds(
                                    context = context,
                                    database = database,
                                    playlistId = jobId,
                                    seeds = seeds(),
                                    alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                    format = format,
                                    playlistTitle = playlist,
                                )
                            }
                        },
                )
            }
        }
        if (songs.isEmpty()) {
            autoPlaylistEmptyState()
            return@ZeroCollectionScreen
        }
        autoPlaylistRuleCards(
            sortType = sortType,
            sortDescending = sortDescending,
            onSortTypeChange = onSortTypeChange,
            onSortDescendingChange = onSortDescendingChange,
        )
        if (searchState.filteredSongs.isEmpty()) {
            item(key = "no_results") { ZeroStatePanel(title = stringResource(R.string.no_results_found), iconRes = R.drawable.search_off) }
        }
        autoPlaylistTrackRows(
            filteredSongs = searchState.filteredSongs,
            wrappedSongs = searchState.wrappedSongs,
            mediaMetadata = mediaMetadata,
            isPlaying = isPlaying,
            selection = searchState.selection,
            selectedCount = searchState.selectedCount,
            onSelectionChange = { searchState.selection = it },
            playerConnection = playerConnection,
            navController = navController,
            menuState = menuState,
            haptics = haptics,
            downloads = downloads,
            onSongClick = onSongClick,
            onToggleLike = viewModel::toggleLike,
        )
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
