/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.ui.main.LocalDatabase
import moe.rukamori.archivetune.ui.main.LocalDownloadUtil
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.constants.DisableBlurKey
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.ui.component.ExpressivePullToRefreshBox
import moe.rukamori.archivetune.ui.component.ImmersiveArtworkTokens
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.ProvideArtworkSurface
import moe.rukamori.archivetune.ui.component.artworkBackground
import moe.rukamori.archivetune.ui.component.rememberArtworkBackground
import moe.rukamori.archivetune.ui.haptics.rememberYumaHaptics
import moe.rukamori.archivetune.ui.navigation.containerTransformCover
import moe.rukamori.archivetune.ui.scaffold.HeaderHazeBackdrop
import moe.rukamori.archivetune.ui.scaffold.rememberHeaderScrollProgress
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.download.PlaylistDownloadCoordinator
import moe.rukamori.archivetune.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import moe.rukamori.archivetune.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import moe.rukamori.archivetune.ui.screens.playlist.download.PlaylistDownloadPanelHost
import moe.rukamori.archivetune.ui.screens.playlist.download.pendingYoutubeIds
import moe.rukamori.archivetune.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import moe.rukamori.archivetune.ui.screens.playlist.download.youtubePlaylistDownloadJobId
import moe.rukamori.archivetune.ui.utils.sendRemoveDownloads
import moe.rukamori.archivetune.ui.screens.playlist.OnlinePlaylistViewModel

@OptIn(ExperimentalMaterial3Api::class)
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
    val (disableBlur) = rememberPreference(DisableBlurKey, false)

    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()
    val lazyListState = rememberLazyListState()
    val hazeState = remember { HazeState() }
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val ytCompletedIds by downloadUtil.completedDownloadIds.collectAsStateWithLifecycle()
    val dbDownloadedIds by remember(database) {
        database.downloadedSongs().map { list -> list.mapTo(hashSetOf()) { it.song.id } }
    }.collectAsStateWithLifecycle(initialValue = emptySet())

    val searchState = rememberOnlinePlaylistSearchState(songs)
    val downloadUiState = rememberOnlinePlaylistDownloadUiState()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { PlaylistDownloadCoordinator.ensureLoaded(context) }

    OnlinePlaylistEffects(
        searchState = searchState,
        downloadUiState = downloadUiState,
        songs = songs,
        downloadUtil = downloadUtil,
        lazyListState = lazyListState,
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
            downloadUiState = downloadUiState,
            searchState = searchState,
            mediaMetadataId = mediaMetadata?.id,
            playerConnection = playerConnection,
            database = database,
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

    val hasHeader =
        !uiState.isLoading &&
                uiState.playlist != null &&
                !searchState.isSearching

    val headerItems = if (hasHeader) 1 else 0
    val hasArtworkBackdrop =
        hasHeader && !uiState.playlist.thumbnail.isNullOrBlank()

    val headerProgress = rememberHeaderScrollProgress(
        lazyListState = lazyListState,
        hasCollapsibleHeader = hasArtworkBackdrop,
        collapseDistance = ImmersiveArtworkTokens.BackdropHeight,
        standardThreshold = 48.dp,
    )

    val playerAwareInsets = LocalPlayerAwareWindowInsets.current
    val imeInsets = WindowInsets.ime
    val contentInsets = if (hasArtworkBackdrop) {
        playerAwareInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    } else {
        playerAwareInsets
    }
    val contentPadding = contentInsets.union(imeInsets).asPaddingValues()

    val fallbackCover = remember(viewModel.playlistId) { containerTransformCover("playlist-${viewModel.playlistId}") }
    val artworkBackground = rememberArtworkBackground(uiState.playlist?.thumbnail ?: fallbackCover)

    val pendingYoutubeIds = downloadUtil.pendingYoutubeIds()
    val newTracksDelta =
        remember(uiState.songs, ytCompletedIds, dbDownloadedIds, pendingYoutubeIds) {
            val anyActive = uiState.songs.any { it.id in pendingYoutubeIds }
            if (anyActive || uiState.songs.isEmpty()) {
                0
            } else {
                val delta =
                    moe.rukamori.archivetune.download.PlaylistDeltaCalculator.compute(
                        trackIds = uiState.songs.map { it.id },
                        downloadedIds = ytCompletedIds + dbDownloadedIds,
                    )
                if (delta.hasNewTracksToSync) delta.missingCount else 0
            }
        }

    ExpressivePullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize().artworkBackground(artworkBackground),
    ) {
        ProvideArtworkSurface(artworkBackground) {
            LazyColumn(
            state = lazyListState,
            contentPadding = contentPadding,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            if (uiState.isLoading) {
                onlinePlaylistShimmerItem()
            } else if (uiState.playlist != null) {
                if (!searchState.isSearching) {
                    onlinePlaylistHeaderItem(
                        playlist = uiState.playlist,
                        isBookmarked = uiState.isBookmarked,
                        downloadState = downloadUiState.downloadState,
                        systemBarsTopPadding = systemBarsTopPadding,
                        actions = actions,
                        headerProgress = headerProgress,
                        disableBlur = disableBlur,
                    )
                }

                item(key = "playlist_download_panel") {
                    PlaylistDownloadPanelHost(
                        playlistId = youtubePlaylistDownloadJobId(uiState.playlist.id),
                        downloadUtil = downloadUtil,
                        onResume = null,
                    )
                }

                if (newTracksDelta > 0) {
                    item(key = "playlist_sync_new_tracks") {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            androidx.compose.material3.FilledTonalButton(onClick = actions.onDownload) {
                                androidx.compose.material3.Icon(
                                    painter = androidx.compose.ui.res.painterResource(moe.rukamori.archivetune.R.drawable.sync),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                                androidx.compose.material3.Text(
                                    text = androidx.compose.ui.res.pluralStringResource(
                                        moe.rukamori.archivetune.R.plurals.playlist_sync_new_tracks,
                                        newTracksDelta,
                                        newTracksDelta,
                                    ),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (uiState.songs.isEmpty() && uiState.error == null) {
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

        OnlinePlaylistScrollbar(
            scrollState = lazyListState,
            headerItems = headerItems,
            modifier =
                Modifier
                    .padding(LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime).asPaddingValues())
                    .align(Alignment.CenterEnd),
        )

        HeaderHazeBackdrop(
            progress = headerProgress,
            hasCollapsibleHeader = hasArtworkBackdrop,
            hazeState = hazeState,
            alwaysShowFallback = true,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        OnlinePlaylistTopBar(
            searchState = searchState,
            playlist = uiState.playlist,
            showTopBarTitle = remember { derivedStateOf { lazyListState.firstVisibleItemIndex > 0 } }.value,
            menuState = menuState,
            navController = navController,
            onMenu = actions.onMenu,
        )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime))
                        .align(Alignment.BottomCenter),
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
