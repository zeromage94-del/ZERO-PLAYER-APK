/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideExplicitKey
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
import re.muwmix.yuma.ui.screens.playlist.OnlinePlaylistViewModel
import re.muwmix.yuma.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.pendingYoutubeIds
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.sendRemoveDownloads
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun OnlinePlaylistScreen(
    navController: NavController,
    viewModel: OnlinePlaylistViewModel = hiltViewModel(),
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
    val dbPlaylist by viewModel.dbPlaylist.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isLoadingMore by viewModel.isLoadingMore.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val downloadUtil = LocalDownloadUtil.current

    val hideExplicit by rememberPreference(key = HideExplicitKey, defaultValue = false)
    val lazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val ytCompletedIds by downloadUtil.completedDownloadIds.collectAsStateWithLifecycle()
    val dbDownloadedIds by remember(database) {
        database.downloadedSongs().map { list -> list.mapTo(hashSetOf()) { it.song.id } }
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    val searchState = rememberOnlinePlaylistSearchState(songs)
    ItemsAtRestEffect(lazyListState) { keys ->
        val shown = keys.toSet()
        viewModel.onSongsShown(searchState.wrappedSongs.filter { onlinePlaylistSongKey(it) in shown }.map { it.item.second.id })
    }
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { PlaylistDownloadCoordinator.ensureLoaded(context) }

    OnlinePlaylistContinuationEffect(
        lazyListState = lazyListState,
        songsCount = songs.size,
        onLoadMore = viewModel::loadMoreSongs,
    )

    val uiState =
        rememberOnlinePlaylistUiState(
            playlist = playlist,
            songs = songs,
            viewCounts = viewCounts,
            isLoading = isLoading,
            isRefreshing = isRefreshing,
            isLoadingMore = isLoadingMore,
            error = error,
            dbPlaylist = dbPlaylist,
            hasContinuation = viewModel.continuation != null,
        )

    val actions =
        rememberOnlinePlaylistActions(
            playlist = playlist,
            songs = songs,
            dbPlaylist = dbPlaylist,
            searchState = searchState,
            mediaMetadataId = mediaMetadata?.id,
            playerConnection = playerConnection,
            database = database,
            downloadUtil = downloadUtil,
            coroutineScope = coroutineScope,
            snackbarHostState = snackbarHostState,
            navController = navController,
            menuState = menuState,
            context = context,
            haptics = haptics,
            onRetry = viewModel::retry,
            onLoadMore = viewModel::loadMoreSongs,
            downloadLauncher = downloadLauncher,
            onRequestRemoveDownloads = { ids -> pendingRemoveIds = ids },
        )

    val fallbackCover = remember(viewModel.playlistId) { containerTransformCover("playlist-${viewModel.playlistId}") }

    val pendingYoutubeIds = downloadUtil.pendingYoutubeIds()
    val newTracksDelta =
        remember(uiState.songs, ytCompletedIds, dbDownloadedIds, pendingYoutubeIds) {
            val anyActive = uiState.songs.any { it.id in pendingYoutubeIds }
            if (anyActive || uiState.songs.isEmpty()) {
                0
            } else {
                val delta =
                    re.muwmix.yuma.download.PlaylistDeltaCalculator.compute(
                        trackIds = uiState.songs.map { it.id },
                        downloadedIds = ytCompletedIds + dbDownloadedIds,
                    )
                if (delta.hasNewTracksToSync) delta.missingCount else 0
            }
        }

    val isHeaderShown = !searchState.isSearching && (uiState.isLoading || uiState.playlist != null)
    ZeroCollectionScreen(
        title = uiState.playlist?.title ?: stringResource(R.string.library_entry_playlist),
        cover = uiState.playlist?.thumbnail ?: fallbackCover,
        listState = lazyListState,
        isHeaderShown = isHeaderShown,
        itemsBeforeTracks = if (isHeaderShown) 1 else 0,
        isRefreshing = uiState.isRefreshing,
        onRefresh = viewModel::refresh,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = uiState.playlist?.title.orEmpty(),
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
                selection = if (searchState.selection) onlinePlaylistSelection(searchState, uiState.playlist, menuState) else null,
                actions = {
                    uiState.playlist?.let { current ->
                        if (current.id != "LM") CollectionLikeButton(isLiked = uiState.isBookmarked, onClick = actions.onLike)
                        CollectionBarButton(R.drawable.ic_search, R.string.search, onClick = { searchState.isSearching = true })
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, actions.onMenu)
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
        if (uiState.isLoading) {
            item(key = ONLINE_PLAYLIST_KEY_SHIMMER, contentType = CONTENT_TYPE_ONLINE_PLAYLIST_SHIMMER) { CollectionSkeleton() }
        } else if (current != null) {
            if (!searchState.isSearching) {
                item(key = ONLINE_PLAYLIST_KEY_HEADER, contentType = CONTENT_TYPE_ONLINE_PLAYLIST_HEADER) {
                    OnlinePlaylistHeader(
                        playlist = current,
                        songs = uiState.songs,
                        isFullyLoaded = !uiState.hasContinuation,
                        newTracksCount = newTracksDelta,
                        actions = actions,
                    )
                }
            } else if (searchState.wrappedSongs.isEmpty()) {
                item(key = "no_results") { ZeroStatePanel(title = stringResource(R.string.no_results_found), iconRes = R.drawable.search_off) }
            }

            if (uiState.songs.isEmpty() && uiState.error == null && !searchState.isSearching) {
                onlinePlaylistEmptyItem()
            }

            onlinePlaylistSongItems(
                wrappedSongs = searchState.wrappedSongs,
                viewCounts = uiState.viewCounts,
                activeMediaId = mediaMetadata?.id,
                isPlaying = isPlaying,
                selection = searchState.selection,
                hideExplicit = hideExplicit,
                actions = actions,
            )

            if (uiState.hasContinuation && uiState.songs.isNotEmpty() && uiState.isLoadingMore) {
                onlinePlaylistLoadingMoreItem()
            }
        } else {
            onlinePlaylistErrorItem(
                error = uiState.error,
                onRetry = actions.onRetry,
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
