/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.EnableSpotifyKey
import re.muwmix.yuma.constants.PlaylistSortDescendingKey
import re.muwmix.yuma.constants.PlaylistSortType
import re.muwmix.yuma.constants.PlaylistSortTypeKey
import re.muwmix.yuma.constants.PureBlackKey
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.extensions.move
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyAccountViewModel
import re.muwmix.yuma.spotify.SpotifyLibraryViewModel
import re.muwmix.yuma.spotify.SpotifyLikedSongsQueue
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.ui.component.CreatePlaylistDialog
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.LibraryEmptyState
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.SpotifyLikedSongsListCard
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.YumaSegmentPosition
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.ui.menu.SpotifyCollectionAction
import re.muwmix.yuma.ui.menu.SpotifyPlaylistMenu
import re.muwmix.yuma.ui.menu.loadSpotifyPlaylistTracks
import re.muwmix.yuma.ui.menu.runSpotifyCollectionAction
import re.muwmix.yuma.ui.screens.library.LibraryPlaylistsViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryPlaylistsScreen(
    navController: NavController,
    filterContent: (@Composable () -> Unit)?,
    selectedTagIds: Set<String>,
    viewModel: LibraryPlaylistsViewModel = hiltViewModel(),
    spotifyLibraryViewModel: SpotifyLibraryViewModel = hiltViewModel(),
    spotifyAccountViewModel: SpotifyAccountViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val menuState = LocalMenuState.current
    val coroutineScope = rememberCoroutineScope()
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val haptics = rememberYumaHaptics()

    val (enableSpotify) = rememberPreference(EnableSpotifyKey, true)
    val spDc by rememberPreference(SpotifySpDcKey, defaultValue = "")
    val spotifyAccountState by spotifyAccountViewModel.uiState.collectAsStateWithLifecycle()
    val likedSongsTotal by spotifyLibraryViewModel.likedSongsTotal.collectAsStateWithLifecycle()
    val isSpotifyActive = enableSpotify && (spotifyAccountState.isAuthenticated || spDc.isNotBlank())
    var query by rememberSaveable { mutableStateOf("") }
    var sourceFilter by rememberSaveable { mutableStateOf(PlaylistSourceFilter.ALL) }
    val likedTitle = stringResource(R.string.spotify_liked_songs)
    val showSpotifyLikedSongs =
        isSpotifyActive &&
            (likedSongsTotal > 0 || spotifyAccountState.isAuthenticated) &&
            sourceFilter != PlaylistSourceFilter.APP &&
            matchesPlaylistQuery(likedTitle, query)
    val spotifyPlaylists by spotifyLibraryViewModel.sortedPlaylists.collectAsStateWithLifecycle()

    val playSpotifyLikedSongs: () -> Unit = {
        playerConnection?.let { conn ->
            coroutineScope.launch {
                val preloadTrack = Spotify.likedSongs(limit = 1, offset = 0).getOrNull()?.items?.firstOrNull()?.track
                val preloadItem = preloadTrack?.let { SpotifyPlaybackResolver.resolveToMetadata(it) }
                conn.playQueue(
                    SpotifyLikedSongsQueue(
                        title = resources.getString(R.string.spotify_liked_songs),
                        preloadItem = preloadItem,
                    ),
                )
            }
        }
    }

    val (sortType, onSortTypeChange) =
        rememberEnumPreference(
            PlaylistSortTypeKey,
            PlaylistSortType.CUSTOM,
        )
    val (sortDescending, onSortDescendingChange) = rememberPreference(PlaylistSortDescendingKey, true)
    var locked by rememberSaveable { mutableStateOf(true) }
    val isDarkTheme = isSystemInDarkTheme()
    val pureBlack by rememberPreference(PureBlackKey, defaultValue = false)

    val playlists by viewModel.allPlaylists.collectAsStateWithLifecycle()
    val filteredPlaylistIds: List<String>? by database
        .playlistIdsByTags(
            if (selectedTagIds.isEmpty()) emptyList() else selectedTagIds.toList(),
        ).collectAsStateWithLifecycle(initialValue = null)

    var showHidden by rememberSaveable { mutableStateOf(false) }

    val visiblePlaylists =
        remember(playlists, selectedTagIds, filteredPlaylistIds, showHidden, query, sourceFilter) {
            val filterIds = filteredPlaylistIds
            if (sourceFilter == PlaylistSourceFilter.SPOTIFY) return@remember emptyList()
            val shown = playlists.filter { showHidden || !it.playlist.isHidden }
            withoutSpotifyMirrorsOfCopies(shown) { it.playlist }.filter { playlist ->
                val name = playlist.playlist.name
                val matchesName = !name.contains("episode", ignoreCase = true) && matchesPlaylistQuery(name, query)
                val matchesTags = selectedTagIds.isEmpty() || (filterIds != null && playlist.id in filterIds)
                matchesName && matchesTags
            }
        }
    // Playlists da conta do Spotify ao lado das do app; as já copiadas para o app aparecem só uma vez.
    val visibleSpotifyPlaylists =
        remember(isSpotifyActive, spotifyPlaylists, playlists, sourceFilter, query, selectedTagIds) {
            if (!isSpotifyActive || selectedTagIds.isNotEmpty()) {
                emptyList()
            } else {
                visibleSpotifyLibraryPlaylists(
                    playlists = spotifyPlaylists,
                    filter = sourceFilter,
                    query = query,
                    copiedSpotifyIds = copiedSpotifyPlaylistIds(playlists.map { it.playlist }),
                )
            }
        }
    val isFiltering = query.isNotBlank() || sourceFilter != PlaylistSourceFilter.ALL
    val openSpotifyPlaylist: (re.muwmix.yuma.spotify.models.SpotifyPlaylist) -> Unit = { playlist ->
        navController.navigate("spotify_playlist/${playlist.id}")
    }
    val playSpotifyPlaylist: (re.muwmix.yuma.spotify.models.SpotifyPlaylist) -> Unit = { playlist ->
        runSpotifyCollectionAction(
            scope = coroutineScope,
            context = context,
            playerConnection = playerConnection,
            title = playlist.name,
            action = SpotifyCollectionAction.PLAY,
            loadTracks = { loadSpotifyPlaylistTracks(playlist.id) },
            onDone = {},
        )
    }
    val openSpotifyPlaylistMenu: (re.muwmix.yuma.spotify.models.SpotifyPlaylist) -> Unit = { playlist ->
        haptics.longPress()
        menuState.show {
            SpotifyPlaylistMenu(
                playlist = playlist,
                navController = navController,
                onOpen = { openSpotifyPlaylist(playlist) },
                onDismiss = menuState::dismiss,
            )
        }
    }
    val mutablePlaylists = remember { mutableStateListOf<Playlist>() }

    var isGridView by rememberSaveable { mutableStateOf(false) }
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    var pendingPlaylistOrderUpdate by remember { mutableStateOf(false) }
    val listHeaderOffset = if (showSpotifyLikedSongs) 1 else 0
    val reorderableState =
        rememberReorderableLazyListState(
            lazyListState = lazyListState,
            scrollThresholdPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
        ) { from, to ->
            val fromIndex = from.index - listHeaderOffset
            val toIndex = to.index - listHeaderOffset
            if (fromIndex in mutablePlaylists.indices && toIndex in mutablePlaylists.indices) {
                mutablePlaylists.move(fromIndex, toIndex)
                pendingPlaylistOrderUpdate = true
            }
        }

    LaunchedEffect(visiblePlaylists) {
        mutablePlaylists.clear()
        mutablePlaylists.addAll(visiblePlaylists)
    }

    LaunchedEffect(reorderableState.isAnyItemDragging) {
        if (!reorderableState.isAnyItemDragging && pendingPlaylistOrderUpdate) {
            viewModel.updateCustomPlaylistOrder(
                mergeVisiblePlaylistOrder(
                    currentOrder = playlists,
                    visibleOrder = mutablePlaylists,
                ),
            )
            pendingPlaylistOrderUpdate = false
        }
    }

    // Dialog launcher
    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.sync() },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ControlRow(
                sortType = sortType,
                sortDescending = sortDescending,
                isGridView = isGridView,
                locked = locked,
                showHidden = showHidden,
                onSortTypeChange = onSortTypeChange,
                onSortDescendingChange = onSortDescendingChange,
                onLockedChange = { locked = it },
                onGridViewChange = { isGridView = it },
                onShowHiddenChange = { showHidden = it },
                onCreatePlaylistClick = { showCreatePlaylistDialog = true },
                filterContent = filterContent,
            )

            LibraryPlaylistSearchRow(
                query = query,
                onQueryChange = { query = it },
                sourceFilter = sourceFilter,
                onSourceFilterChange = { sourceFilter = it },
                showSourceFilter = isSpotifyActive,
            )

            // Main Content
            if (isGridView) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom).asPaddingValues(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
                ) {
                    if (showSpotifyLikedSongs) {
                        item(
                            span = { GridItemSpan(maxLineSpan) },
                            key = "spotify_liked_songs",
                            contentType = "spotify_liked_songs",
                        ) {
                            SpotifyLikedSongsListCard(
                                likedSongsTotal = likedSongsTotal,
                                position = YumaSegmentPosition.Single,
                                onClick = { navController.navigate("spotify_liked_songs") },
                                onPlay = playSpotifyLikedSongs,
                            )
                        }
                    }

                    if (visiblePlaylists.isEmpty() && visibleSpotifyPlaylists.isEmpty()) {
                        if (selectedTagIds.isEmpty() || filteredPlaylistIds != null) {
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }, key = KEY_EMPTY_PLAYLISTS_GRID) {
                                LibraryEmptyState(
                                    iconRes = R.drawable.queue_music,
                                    titleRes = R.string.no_playlists_yet,
                                    subtitleRes = R.string.library_playlists_subtitle,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        }
                    } else {
                        items(
                            items = visiblePlaylists,
                            key = { playlist -> playlist.id },
                            contentType = { CONTENT_TYPE_PLAYLIST_GRID },
                        ) { playlist ->
                            PlaylistGridCard(
                                playlist = playlist,
                                onClick = {
                                    openPlaylist(navController, playlist)
                                },
                                onPlay = {
                                    playerConnection?.let { conn ->
                                        coroutineScope.launch {
                                            database.playlistSongs(playlist.id).firstOrNull()?.let { songs ->
                                                if (songs.isNotEmpty()) {
                                                    conn.playQueue(ListQueue(items = songs.map { it.song.toMediaItem() }))
                                                }
                                            }
                                        }
                                    }
                                },
                                onLongClick = {
                                    haptics.longPress()
                                    menuState.show {
                                        triggerPlaylistMenu(playlist, coroutineScope, menuState)
                                    }
                                },
                            )
                        }
                    }
                    items(
                        items = visibleSpotifyPlaylists,
                        key = { playlist -> "spotify_playlist_${playlist.id}" },
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = { CONTENT_TYPE_SPOTIFY_PLAYLIST },
                    ) { playlist ->
                        SpotifyPlaylistListRow(
                            playlist = playlist,
                            onClick = { openSpotifyPlaylist(playlist) },
                            onPlay = { playSpotifyPlaylist(playlist) },
                            onMenuClick = { openSpotifyPlaylistMenu(playlist) },
                        )
                    }
                }
            } else {
                val listPlaylists = if (sortType == PlaylistSortType.CUSTOM) mutablePlaylists else visiblePlaylists
                // Arrastar com busca ou filtro ligados reordenaria uma lista parcial: só na lista inteira.
                val showDragHandles = sortType == PlaylistSortType.CUSTOM && !locked && !isFiltering
                LazyColumn(
                    state = lazyListState,
                    contentPadding = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom).asPaddingValues(),
                    verticalArrangement = Arrangement.spacedBy(SettingsDimensions.LibraryItemGap),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
                ) {
                    if (showSpotifyLikedSongs) {
                        item(
                            key = "spotify_liked_songs",
                            contentType = "spotify_liked_songs",
                        ) {
                            SpotifyLikedSongsListCard(
                                likedSongsTotal = likedSongsTotal,
                                position = YumaSegmentPosition.Single,
                                onClick = { navController.navigate("spotify_liked_songs") },
                                onPlay = playSpotifyLikedSongs,
                            )
                        }
                    }

                    if (listPlaylists.isEmpty() && visibleSpotifyPlaylists.isEmpty()) {
                        if (selectedTagIds.isEmpty() || filteredPlaylistIds != null) {
                            item(key = KEY_EMPTY_PLAYLISTS) {
                                LibraryEmptyState(
                                    iconRes = R.drawable.queue_music,
                                    titleRes = R.string.no_playlists_yet,
                                    subtitleRes = R.string.library_playlists_subtitle,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = listPlaylists,
                            key = { _, playlist -> playlist.id },
                            contentType = { _, _ -> CONTENT_TYPE_PLAYLIST_LIST },
                        ) { index, playlist ->
                            ReorderableItem(
                                state = reorderableState,
                                key = playlist.id,
                            ) { isDragging ->
                                // Camada offscreen só durante o arraste: em todos os itens o tempo todo ela
                                // custava uma textura por linha a cada frame de scroll.
                                PlaylistListCard(
                                    modifier =
                                        Modifier.graphicsLayer {
                                            compositingStrategy =
                                                if (isDragging) {
                                                    androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                                                } else {
                                                    androidx.compose.ui.graphics.CompositingStrategy.Auto
                                                }
                                        },
                                    playlist = playlist,
                                    position = YumaSegmentPosition.Single,
                                    onClick = {
                                        openPlaylist(navController, playlist)
                                    },
                                    onPlay = {
                                        playerConnection?.let { conn ->
                                            coroutineScope.launch {
                                                database.playlistSongs(playlist.id).firstOrNull()?.let { songs ->
                                                    if (songs.isNotEmpty()) {
                                                        conn.playQueue(ListQueue(items = songs.map { it.song.toMediaItem() }))
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onMenuClick = {
                                        menuState.show {
                                            triggerPlaylistMenu(playlist, coroutineScope, menuState)
                                        }
                                    },
                                    showDragHandle = showDragHandles,
                                    dragHandleModifier =
                                        Modifier
                                            .draggableHandle()
                                            .graphicsLayer { alpha = 0.99f },
                                )
                            }
                        }
                    }
                    items(
                        items = visibleSpotifyPlaylists,
                        key = { playlist -> "spotify_playlist_${playlist.id}" },
                        contentType = { CONTENT_TYPE_SPOTIFY_PLAYLIST },
                    ) { playlist ->
                        SpotifyPlaylistListRow(
                            playlist = playlist,
                            onClick = { openSpotifyPlaylist(playlist) },
                            onPlay = { playSpotifyPlaylist(playlist) },
                            onMenuClick = { openSpotifyPlaylistMenu(playlist) },
                        )
                    }
                }
            }
        }
    }
}

private const val CONTENT_TYPE_SPOTIFY_PLAYLIST = "library_spotify_playlist"

/** Busca por nome e filtro por fonte (todas, do app, do Spotify) da aba Playlists. */
@Composable
private fun LibraryPlaylistSearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    sourceFilter: PlaylistSourceFilter,
    onSourceFilterChange: (PlaylistSourceFilter) -> Unit,
    showSourceFilter: Boolean,
) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier.padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.material3.TextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { androidx.compose.material3.Text(stringResource(R.string.search_playlists)) },
            leadingIcon = {
                androidx.compose.material3.Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_search),
                    contentDescription = null,
                )
            },
            trailingIcon =
                if (query.isNotEmpty()) {
                    {
                        androidx.compose.material3.IconButton(onClick = { onQueryChange("") }) {
                            androidx.compose.material3.Icon(
                                painter = androidx.compose.ui.res.painterResource(R.drawable.close),
                                contentDescription = stringResource(R.string.close),
                            )
                        }
                    }
                } else {
                    null
                },
            shape = androidx.compose.foundation.shape.CircleShape,
            colors =
                androidx.compose.material3.TextFieldDefaults.colors(
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (showSourceFilter) {
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaylistSourceFilter.entries.forEach { filter ->
                    re.muwmix.yuma.ui.component.YumaChip(
                        label =
                            stringResource(
                                when (filter) {
                                    PlaylistSourceFilter.ALL -> R.string.filter_all
                                    PlaylistSourceFilter.APP -> R.string.playlists_filter_app
                                    PlaylistSourceFilter.SPOTIFY -> R.string.spotify_integration
                                },
                            ),
                        selected = sourceFilter == filter,
                        onClick = { onSourceFilterChange(filter) },
                    )
                }
            }
        }
    }
}
