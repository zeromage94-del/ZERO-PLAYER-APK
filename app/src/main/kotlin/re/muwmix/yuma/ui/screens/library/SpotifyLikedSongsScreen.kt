/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.library

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.DisableBlurKey
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.spotify.SpotifyAccountViewModel
import re.muwmix.yuma.spotify.SpotifyLikedSongsViewModel
import re.muwmix.yuma.spotify.SpotifyLikedSongsQueue
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.ui.component.artworkBackground
import re.muwmix.yuma.ui.component.rememberArtworkBackground
import re.muwmix.yuma.ui.component.DraggableScrollbar
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.menu.SpotifyTrackMenu
import re.muwmix.yuma.ui.scaffold.HeaderHazeBackdrop
import re.muwmix.yuma.ui.scaffold.rememberHeaderScrollProgress
import re.muwmix.yuma.ui.screens.settings.SpotifyLoginFallback
import re.muwmix.yuma.ui.screens.settings.SpotifyLoginSheet
import re.muwmix.yuma.ui.screens.playlist.download.pendingYoutubeIds
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberPreference
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.constants.SpotifyLikedSortDescendingKey
import re.muwmix.yuma.constants.SpotifyLikedSortTypeKey
import re.muwmix.yuma.spotify.SpotifyLikedSortType
import re.muwmix.yuma.spotify.sortSpotifyLikedTracks
import re.muwmix.yuma.spotify.spotifyAwareQueue
import re.muwmix.yuma.spotify.toPlaceholderId
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.component.YumaSortHeader
import re.muwmix.yuma.ui.menu.SpotifyTracksSelectionMenu
import re.muwmix.yuma.utils.rememberEnumPreference
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyLikedSongsScreen(
    navController: NavHostController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: SpotifyLikedSongsViewModel = hiltViewModel(),
    spotifyAccountViewModel: SpotifyAccountViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val total by viewModel.total.collectAsStateWithLifecycle()
    val spotifyState by spotifyAccountViewModel.uiState.collectAsStateWithLifecycle()
    var showSpotifyLogin by remember { mutableStateOf(false) }

    val playerConnection = LocalPlayerConnection.current
    val database = playerConnection?.service?.database
    val syncUtils = playerConnection?.service?.syncUtils
    val likedKeys by remember(database) {
        database?.likedSpotifyTrackKeys()?.map { it.toSet() } ?: kotlinx.coroutines.flow.flowOf(emptySet())
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val coroutineScope = rememberCoroutineScope()
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val downloadUtil = re.muwmix.yuma.ui.main.LocalDownloadUtil.current
    val likedDownloadLauncher = re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher()
    re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs(likedDownloadLauncher)
    val likedDownloadJob by remember {
        re.muwmix.yuma.download.PlaylistDownloadCoordinator.jobs.map { it["spotify_liked"] }
    }.collectAsStateWithLifecycle(initialValue = null)
    val likedTitle = androidx.compose.ui.res.stringResource(R.string.spotify_liked_songs)
    val isPlaying by playerConnection?.isPlaying?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }
    val mediaMetadata by playerConnection?.mediaMetadata?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf<MediaMetadata?>(null) }
    val hazeState = remember { HazeState() }
    val lazyListState = rememberLazyListState()
    val headerProgress = rememberHeaderScrollProgress(
        lazyListState = lazyListState,
        hasCollapsibleHeader = true,
    )
    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()

    val showTopBarTitle by remember {
        derivedStateOf { lazyListState.firstVisibleItemIndex > 0 }
    }

    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val focusRequester = remember { FocusRequester() }

    val (sortType, onSortTypeChange) = rememberEnumPreference(SpotifyLikedSortTypeKey, SpotifyLikedSortType.ADDED)
    val (sortDescending, onSortDescendingChange) = rememberPreference(SpotifyLikedSortDescendingKey, true)
    val isApiOrder = sortType == SpotifyLikedSortType.ADDED && sortDescending
    // Fora da ordem da API, ordenar só as páginas já carregadas mostraria uma lista errada: carrega tudo.
    LaunchedEffect(isApiOrder) {
        if (!isApiOrder) viewModel.ensureAllLoaded()
    }
    val sortedTracks = remember(tracks, sortType, sortDescending) { sortSpotifyLikedTracks(tracks, sortType, sortDescending) }

    var isSelecting by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    val selectedIdSet = remember(selectedIds) { selectedIds.toSet() }
    fun exitSelection() {
        isSelecting = false
        selectedIds = emptyList()
    }
    if (isSelecting) {
        BackHandler { exitSelection() }
    }

    val filteredTracks =
        remember(sortedTracks, query.text) {
            val searchQuery = query.text.trim()
            if (searchQuery.isEmpty()) {
                sortedTracks
            } else {
                sortedTracks.filter { track ->
                    track.name.contains(searchQuery, ignoreCase = true) ||
                        track.artists.any { artist -> artist.name.contains(searchQuery, ignoreCase = true) } ||
                        track.album?.name?.contains(searchQuery, ignoreCase = true) == true
                }
            }
        }

    val loadedDurationMs =
        remember(tracks) {
            tracks.sumOf { track -> track.durationMs.toLong() }
        }

    val (disableBlur) = rememberPreference(DisableBlurKey, false)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val errorContainerColor = MaterialTheme.colorScheme.errorContainer

    val gradientColors = remember(errorContainerColor) {
        listOf(errorContainerColor)
    }



    LaunchedEffect(isSearching) {
        if (isSearching) focusRequester.requestFocus()
    }

    LaunchedEffect(lazyListState) {
        snapshotFlow {
            lazyListState.layoutInfo.visibleItemsInfo
                .lastOrNull()
                ?.index
        }.collect { lastVisibleIndex ->
            if (
                tracks.size >= 5 &&
                lastVisibleIndex != null &&
                lastVisibleIndex >= tracks.size - 5
            ) {
                viewModel.loadMoreSongs()
            }
        }
    }

    if (isSearching) {
        BackHandler {
            isSearching = false
            query = TextFieldValue()
        }
    }

    /**
     * Toca a partir de [startTrackId] na ordem mostrada. Com a lista inteira na tela (ou ordenada/filtrada),
     * usa a mesma fila das playlists do Spotify, que resolve cada faixa na hora de tocar. Com páginas ainda
     * por carregar na ordem da API, a fila das curtidas continua buscando as próximas sozinha — também sem
     * esperar resolver a primeira faixa antes de começar.
     */
    @SuppressLint("LocalContextGetResourceValueCall")
    fun playPlaylist(
        startTrackId: String? = null,
        shuffled: Boolean = false,
    ) {
        val source = if (isSearching) filteredTracks else sortedTracks
        val queueTracks = if (shuffled) source.shuffled() else source
        if (queueTracks.isEmpty()) return
        val startIndex = startTrackId?.let { id -> queueTracks.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        val requestToken = playerConnection?.beginPlayQueueRequest() ?: return
        val title = context.getString(R.string.spotify_liked_songs)
        val fullyLoaded = total <= 0 || tracks.size >= total
        val queue =
            if (fullyLoaded || !isApiOrder || isSearching || shuffled) {
                val startId = queueTracks[startIndex].toPlaceholderId() ?: return
                val items = queueTracks.mapNotNull { it.toPlaceholderMetadata() }
                val queueStart = items.indexOfFirst { it.id == startId }.takeIf { it >= 0 } ?: return
                spotifyAwareQueue(title = title, items = items, startIndex = queueStart)
            } else {
                SpotifyLikedSongsQueue(
                    title = title,
                    allTracks = queueTracks,
                    startIndex = startIndex,
                    totalCount = total,
                )
            }
        playerConnection.playQueueIfCurrent(queue, generation = requestToken)
    }

    fun openOverflowMenu() {
        menuState.show {
            SpotifyLikedOverflowMenu(
                title = likedTitle,
                hasTracks = tracks.isNotEmpty(),
                onPlay = { playPlaylist() },
                onShuffle = { playPlaylist(shuffled = true) },
                onDownload = {
                    likedDownloadLauncher.open(
                        scope = coroutineScope,
                        jobId = "spotify_liked",
                        name = likedTitle,
                        loadSeeds = { viewModel.loadAllTracks().distinctBy { it.id }.map(re.muwmix.yuma.download.DownloadTrackSeed::of) },
                    )
                },
                loadAllTracks = viewModel::loadAllTracks,
                onSelect = { isSelecting = true },
                onDismiss = menuState::dismiss,
            )
        }
    }

    if (showSpotifyLogin) {
        SpotifyLoginSheet(
            onDismiss = { showSpotifyLogin = false },
            onCookiesCaptured = { spDc, spKey ->
                spotifyAccountViewModel.connectWithCookies(spDc = spDc, spKey = spKey)
                showSpotifyLogin = false
                viewModel.refresh()
            },
        )
    }

    // Mesmo fundo das outras telas de detalhe (cor da capa, um drawRect): o gradiente manual alocava
    // dois Brush por frame de scroll.
    val likedArtwork = tracks.firstOrNull()?.album?.images?.firstOrNull()?.url
    val artworkBackground = rememberArtworkBackground(likedArtwork, enabled = !disableBlur)

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = viewModel::refresh,
        modifier =
            Modifier
                .fillMaxSize()
                .artworkBackground(artworkBackground),
    ) {
        if (!spotifyState.isAuthenticated) {
            SpotifyLoginFallback(
                onLoginClick = { showSpotifyLogin = true },
                modifier = Modifier.padding(top = systemBarsTopPadding + AppBarHeight)
            )
        } else {
            LazyColumn(
                state = lazyListState,
                contentPadding = LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime).asPaddingValues(),
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(hazeState),
            ) {
                if (!isSearching) {
                    item(key = "header") {
                        SpotifyLikedHeaderHero(
                            total = total,
                            tracksCount = tracks.size,
                            loadedDurationMs = loadedDurationMs,
                            hasTracks = tracks.isNotEmpty(),
                            gradientColors = gradientColors,
                            onRefresh = viewModel::refresh,
                            onPlay = { playPlaylist() },
                            onShuffle = { playPlaylist(shuffled = true) },
                            onDownload = {
                                likedDownloadLauncher.open(
                                    scope = coroutineScope,
                                    jobId = "spotify_liked",
                                    name = likedTitle,
                                    // Todas as curtidas, não só as páginas que já rolaram na tela.
                                    loadSeeds = {
                                        viewModel.loadAllTracks().distinctBy { it.id }.map(re.muwmix.yuma.download.DownloadTrackSeed::of)
                                    },
                                )
                            },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = systemBarsTopPadding + AppBarHeight),
                        )
                    }
                    if (likedDownloadJob != null) {
                        item(key = "spotify_liked_download_panel") {
                            re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadPanelHost(
                                playlistId = "spotify_liked",
                                downloadUtil = downloadUtil,
                                onResume = database?.takeIf { tracks.isNotEmpty() }?.let { db ->
                                    { format ->
                                        re.muwmix.yuma.download.PlaylistDownloadCoordinator.start(
                                            context = context,
                                            database = db,
                                            playlistId = "spotify_liked",
                                            tracks = tracks,
                                            alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                            format = format,
                                            pendingYoutubeIds = downloadUtil.pendingYoutubeIds(),
                                            playlistTitle = likedTitle,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }

                if (!isSearching && tracks.isNotEmpty()) {
                    item(key = "sort_header") {
                        YumaSortHeader(
                            sortType = sortType,
                            sortDescending = sortDescending,
                            onSortTypeChange = onSortTypeChange,
                            onSortDescendingChange = onSortDescendingChange,
                            sortTypeText = { type ->
                                when (type) {
                                    SpotifyLikedSortType.ADDED -> R.string.sort_by_create_date
                                    SpotifyLikedSortType.NAME -> R.string.sort_by_name
                                    SpotifyLikedSortType.ARTIST -> R.string.sort_by_artist
                                    SpotifyLikedSortType.ALBUM -> R.string.sort_by_album
                                }
                            },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }

                spotifyLikedTrackList(
                    isLoading = isLoading,
                    tracksIsEmpty = tracks.isEmpty(),
                    error = error,
                    filteredTracks = filteredTracks,
                    isQueryBlank = query.text.isBlank(),
                    mediaMetadata = mediaMetadata,
                    resolvingTrackId = null,
                    isPlaying = isPlaying,
                    likedKeys = likedKeys,
                    isSelecting = isSelecting,
                    selectedIds = selectedIdSet,
                    onToggleSelect = { track ->
                        selectedIds = if (track.id in selectedIdSet) selectedIds - track.id else selectedIds + track.id
                    },
                    onToggleLike = if (database != null) {
                        { track ->
                            coroutineScope.launch(Dispatchers.IO) {
                                SpotifyLibraryMutations.toggleTrackLike(track, database, syncUtils)
                            }
                        }
                    } else null,
                    onTrackLongClick = { track ->
                        haptics.longPress()
                        menuState.show {
                            SpotifyTrackMenu(
                                track = track,
                                navController = navController,
                                onPlay = { playPlaylist(startTrackId = track.id) },
                                onDismiss = menuState::dismiss,
                            )
                        }
                    },
                    onTrackClick = { track, _, trackIsActive ->
                        if (trackIsActive) {
                            playerConnection?.player?.togglePlayPause()
                        } else {
                            playPlaylist(startTrackId = track.id)
                        }
                    },
                )
            }

            DraggableScrollbar(
                modifier =
                    Modifier
                        .padding(
                            LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime).asPaddingValues(),
                        ).align(Alignment.CenterEnd),
                scrollState = lazyListState,
                headerItems = if (!isSearching) 2 else 0,
            )
        }

        HeaderHazeBackdrop(
            progress = headerProgress,
            hasCollapsibleHeader = true,
            hazeState = hazeState,
            alwaysShowFallback = true,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        SpotifyLikedTopBar(
            isSearching = isSearching,
            query = query,
            showTopBarTitle = showTopBarTitle,
            focusRequester = focusRequester,
            scrollBehavior = scrollBehavior,
            onQueryChange = { query = it },
            onNavigationClick = {
                if (isSearching) {
                    isSearching = false
                    query = TextFieldValue()
                } else {
                    navController.navigateUp()
                }
            },
            onNavigationLongClick = {
                if (!isSearching) navController.backToMain()
            },
            onSearchClick = { isSearching = true },
            onMenuClick = ::openOverflowMenu,
            selectedCount = if (isSelecting) selectedIds.size else null,
            onSelectAll = {
                val visibleIds = filteredTracks.map { it.id }
                selectedIds = if (selectedIdSet.containsAll(visibleIds)) emptyList() else visibleIds
            },
            onSelectionMenuClick = {
                val selection = tracks.filter { it.id in selectedIdSet }
                if (selection.isNotEmpty()) {
                    menuState.show {
                        SpotifyTracksSelectionMenu(
                            tracks = selection,
                            likedKeys = likedKeys,
                            onDismiss = menuState::dismiss,
                            clearAction = ::exitSelection,
                        )
                    }
                }
            },
            onExitSelection = ::exitSelection,
        )
    }
}

/** Menu da barra superior das curtidas: tocar, aleatório, baixar, exportar .m3u8 e seleção múltipla. */
@Composable
private fun SpotifyLikedOverflowMenu(
    title: String,
    hasTracks: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: () -> Unit,
    loadAllTracks: suspend () -> List<re.muwmix.yuma.spotify.models.SpotifyTrack>,
    onSelect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun action(icon: Int, label: String, onClick: () -> Unit) =
        re.muwmix.yuma.ui.component.NewAction(
            icon = {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            text = label,
            onClick = onClick,
        )
    val playLabel = stringResource(R.string.play)
    val shuffleLabel = stringResource(R.string.shuffle)
    val downloadLabel = stringResource(R.string.action_download)
    val exportLabel = stringResource(R.string.export_m3u8)
    val selectLabel = stringResource(R.string.select)
    LazyColumn(
        contentPadding = PaddingValues(bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()),
    ) {
        item {
            re.muwmix.yuma.ui.component.NewActionGrid(
                actions =
                    buildList {
                        if (hasTracks) {
                            add(action(R.drawable.play, playLabel) { onDismiss(); onPlay() })
                            add(action(R.drawable.shuffle, shuffleLabel) { onDismiss(); onShuffle() })
                            add(action(R.drawable.download, downloadLabel) { onDismiss(); onDownload() })
                            add(
                                action(R.drawable.share, exportLabel) {
                                    re.muwmix.yuma.ui.menu.runSpotifyCollectionAction(
                                        scope = scope,
                                        context = context,
                                        playerConnection = null,
                                        title = title,
                                        action = re.muwmix.yuma.ui.menu.SpotifyCollectionAction.EXPORT_M3U8,
                                        loadTracks = loadAllTracks,
                                        onDone = onDismiss,
                                    )
                                },
                            )
                            add(action(R.drawable.select_all, selectLabel) { onDismiss(); onSelect() })
                        }
                    },
            )
        }
    }
}
