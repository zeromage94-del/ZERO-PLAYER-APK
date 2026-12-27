/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.playlist

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.firstOrNull
import re.muwmix.yuma.App
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistSong
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionLikeButton
import re.muwmix.yuma.ui.screens.collection.CollectionSearch
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.playlist.LocalPlaylistViewModel
import re.muwmix.yuma.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.sendRemoveDownloads
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun LocalPlaylistScreen(
    navController: NavController,
    viewModel: LocalPlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val database = LocalDatabase.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val songs by viewModel.playlistSongs.collectAsStateWithLifecycle()
    val viewCounts by viewModel.viewCounts.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val sortType by viewModel.sortType.collectAsStateWithLifecycle()
    val sortDescending by viewModel.sortDescending.collectAsStateWithLifecycle()

    val uiState = rememberLocalPlaylistUiState(playlist, songs, sortType, sortDescending, viewCounts, isRefreshing)
    var locked by rememberSaveable { mutableStateOf(true) }
    val swipeToSongEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)

    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val downloadUtil = LocalDownloadUtil.current
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    val jobId = "local_playlist:${viewModel.playlistId}"
    val searchState = rememberLocalPlaylistSearchState(songs)
    val mutableSongs = remember { mutableStateListOf<PlaylistSong>() }

    val editable: Boolean = playlist?.playlist?.isEditable == true
    val pickCoverLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            updateLocalPlaylistCover(context, database, playlist, uri)
        }

    val lazyListState = rememberLazyListState()
    ItemsAtRestEffect(lazyListState) { keys ->
        val shown = keys.toSet()
        viewModel.onSongsShown(songs.filter { it.map.id in shown && !it.song.song.isLocal }.map { it.song.id })
    }
    val hasSongs = (playlist?.songCount ?: 0) > 0
    val headerItems =
        when {
            searchState.isSearching -> 0
            hasSongs -> 2
            else -> 1
        }

    var dragInfo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val reorderableState =
        rememberLocalPlaylistReorderableState(
            lazyListState = lazyListState,
            headerItems = headerItems,
            mutableSongs = mutableSongs,
            dragInfo = dragInfo,
            onDragInfoChange = { dragInfo = it },
        )

    val seeds = { songs.mapIndexed { index, song -> DownloadTrackSeed.of(song.song, trackNumber = index + 1) } }
    val actions =
        rememberLocalPlaylistActions(
            playlist = playlist,
            songs = songs,
            playlistId = viewModel.playlistId,
            playerConnection = playerConnection,
            mediaMetadataId = mediaMetadata?.id,
            database = database,
            downloadUtil = downloadUtil,
            context = context,
            coroutineScope = coroutineScope,
            snackbarHostState = snackbarHostState,
            onConfirmRemove = { pendingRemoveIds = it },
            onStartDownload = {
                downloadLauncher.open(
                    scope = coroutineScope,
                    jobId = jobId,
                    name = playlist?.playlist?.name.orEmpty().ifBlank { "Playlist" },
                    loadSeeds = { seeds() },
                )
            },
            onSortTypeChange = { viewModel.updateSortPreference(it, sortDescending) },
            onSortDescendingChange = { viewModel.updateSortPreference(sortType, it) },
            onRefresh = viewModel::refresh,
        )

    LocalPlaylistEffects(
        searchState = searchState,
        songs = songs,
        mutableSongs = mutableSongs,
        isDragging = reorderableState.isAnyItemDragging,
        dragInfo = dragInfo,
        onReorderCommit = actions.onReorderCommit,
        onResetDragInfo = { dragInfo = null },
    )

    val fallbackCover = remember(viewModel.playlistId) { containerTransformCover("playlist-${viewModel.playlistId}") }

    fun openMenu(current: Playlist) {
        menuState.show {
            LocalPlaylistMenu(
                playlist = current,
                coroutineScope = App.applicationScopeOrNull() ?: coroutineScope,
                onDismiss = menuState::dismiss,
                onPickCover = { pickCoverLauncher.launch(arrayOf("image/*")) },
                onSync = actions.onSync,
                onOpenPlaylist = { navController.navigate("local_playlist/$it") },
                onDeleted = { navController.popBackStack() },
            )
        }
    }

    ZeroCollectionScreen(
        title = playlist?.playlist?.name ?: stringResource(R.string.library_entry_playlist),
        cover = playlist?.thumbnails?.firstOrNull() ?: fallbackCover,
        listState = lazyListState,
        isHeaderShown = !searchState.isSearching,
        itemsBeforeTracks = headerItems,
        isRefreshing = isRefreshing,
        onRefresh = actions.onRefresh,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = playlist?.playlist?.name.orEmpty(),
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
                search =
                    if (searchState.isSearching) {
                        CollectionSearch(
                            query = searchState.query.text,
                            onQueryChange = { searchState.query = TextFieldValue(it) },
                            onClose = {
                                searchState.isSearching = false
                                searchState.query = TextFieldValue()
                            },
                        )
                    } else {
                        null
                    },
                selection = if (searchState.selection) localPlaylistSelection(searchState, playlist, menuState) else null,
                actions = {
                    playlist?.let { current ->
                        if (!editable) {
                            CollectionLikeButton(isLiked = current.playlist.bookmarkedAt != null, onClick = actions.onToggleLike)
                        }
                        if (hasSongs) {
                            CollectionBarButton(R.drawable.ic_search, R.string.search, onClick = { searchState.isSearching = true })
                        }
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, onClick = { openMenu(current) })
                    }
                },
            )
        },
        overlay = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime))
                        .align(Alignment.BottomCenter),
            )
        },
    ) {
        val current = uiState.playlist
        if (current == null) {
            item(key = "loading") { CollectionSkeleton() }
            return@ZeroCollectionScreen
        }
        if (!searchState.isSearching) {
            item(key = LOCAL_PLAYLIST_KEY_HEADER, contentType = CONTENT_TYPE_LOCAL_PLAYLIST_HEADER) {
                LocalPlaylistHeader(
                    playlist = current,
                    songs = songs,
                    jobId = jobId,
                    actions = actions,
                    onResume =
                        songs.takeIf { it.isNotEmpty() }?.let {
                            { format ->
                                PlaylistDownloadCoordinator.startSeeds(
                                    context = context,
                                    database = database,
                                    playlistId = jobId,
                                    seeds = seeds(),
                                    alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                    format = format,
                                    playlistTitle = current.playlist.name,
                                )
                            }
                        },
                )
            }
            if (hasSongs) {
                localPlaylistSortHeaderItem(
                    sortType = uiState.sortType,
                    sortDescending = uiState.sortDescending,
                    onSortTypeChange = actions.onSortTypeChange,
                    onSortDescendingChange = actions.onSortDescendingChange,
                    editable = editable,
                    locked = locked,
                    onToggleLock = { locked = !locked },
                )
            } else if ((current.playlist.remoteSongCount ?: 0) == 0) {
                localPlaylistEmptyItem()
            }
        } else if (searchState.filteredSongs.isEmpty()) {
            item(key = "no_results") { ZeroStatePanel(title = stringResource(R.string.no_results_found), iconRes = R.drawable.search_off) }
        }

        localPlaylistSongs(
            searchState = searchState,
            mutableSongs = mutableSongs,
            reorderableState = reorderableState,
            lazyListState = lazyListState,
            mediaMetadataId = mediaMetadata?.id,
            isPlaying = isPlaying,
            uiState = uiState,
            locked = locked,
            editable = editable,
            swipeToSongEnabled = swipeToSongEnabled,
            navController = navController,
            menuState = menuState,
            coroutineScope = coroutineScope,
            database = database,
            snackbarHostState = snackbarHostState,
            context = context,
            playerConnection = playerConnection,
            haptics = haptics,
        )

        if (!searchState.selection && !searchState.isSearching) {
            item(key = LOCAL_PLAYLIST_KEY_SUGGESTIONS, contentType = CONTENT_TYPE_LOCAL_PLAYLIST_SUGGESTIONS) {
                PlaylistSuggestionsSection(
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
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
