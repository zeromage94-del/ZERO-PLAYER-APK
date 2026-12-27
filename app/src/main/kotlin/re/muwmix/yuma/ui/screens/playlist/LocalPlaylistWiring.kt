/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package re.muwmix.yuma.ui.screens.playlist

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.util.fastAny
import androidx.navigation.NavController
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.constants.PlaylistSongSortType
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistSong
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.extensions.move
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.PlaylistPage
import re.muwmix.yuma.innertube.utils.completed
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.LocalMixQueue
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.menu.SelectionSongMenu
import re.muwmix.yuma.ui.menu.playlist.syncErrorDetail
import re.muwmix.yuma.ui.menu.removeSongFromRemotePlaylist
import re.muwmix.yuma.ui.screens.collection.onCollectionDownloadClick
import re.muwmix.yuma.utils.LikeSourceResolver
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import timber.log.Timber

@Composable
fun rememberLocalPlaylistUiState(
    playlist: Playlist?,
    songs: List<PlaylistSong>,
    sortType: PlaylistSongSortType,
    sortDescending: Boolean,
    viewCounts: Map<String, Int>,
    isRefreshing: Boolean,
): LocalPlaylistUiState =
    remember(playlist, songs, sortType, sortDescending, viewCounts, isRefreshing) {
        LocalPlaylistUiState(
            playlist = playlist,
            songs = songs,
            sortType = sortType,
            sortDescending = sortDescending,
            viewCounts = viewCounts,
            isRefreshing = isRefreshing,
        )
    }

@Stable
class LocalPlaylistSearchState(
    isSearchingState: androidx.compose.runtime.MutableState<Boolean>,
    queryState: androidx.compose.runtime.MutableState<TextFieldValue>,
    selectionState: androidx.compose.runtime.MutableState<Boolean>,
    selectedSongMapIdsState: androidx.compose.runtime.MutableState<Set<Int>>,
    val filteredSongs: List<PlaylistSong>,
    val visibleSongMapIds: Set<Int>,
    val selectedPlaylistSongs: List<PlaylistSong>,
) {
    var isSearching by isSearchingState
    var query by queryState
    var selection by selectionState
    var selectedSongMapIds by selectedSongMapIdsState
}

@Composable
fun rememberLocalPlaylistSearchState(songs: List<PlaylistSong>): LocalPlaylistSearchState {
    val isSearchingState = rememberSaveable { mutableStateOf(false) }
    val queryState = rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val selectionState = remember { mutableStateOf(false) }
    val selectedSongMapIdsState = remember { mutableStateOf(emptySet<Int>()) }

    val query = queryState.value
    val filteredSongs =
        remember(songs, query) {
            val searchQuery = query.text.trim()
            if (searchQuery.isEmpty()) {
                songs
            } else {
                songs.filter { song ->
                    song.song.song.title.contains(searchQuery, ignoreCase = true) ||
                        song.song.artists.fastAny { it.name.contains(searchQuery, ignoreCase = true) }
                }
            }
        }
    val visibleSongMapIds = remember(filteredSongs) { filteredSongs.map { it.map.id }.toSet() }
    val selectedPlaylistSongs =
        remember(filteredSongs, selectedSongMapIdsState.value) {
            filteredSongs.filter { it.map.id in selectedSongMapIdsState.value }
        }

    if (isSearchingState.value) {
        BackHandler {
            isSearchingState.value = false
            queryState.value = TextFieldValue()
        }
    } else if (selectionState.value) {
        BackHandler { selectionState.value = false }
    }

    return remember(filteredSongs, visibleSongMapIds, selectedPlaylistSongs) {
        LocalPlaylistSearchState(
            isSearchingState = isSearchingState,
            queryState = queryState,
            selectionState = selectionState,
            selectedSongMapIdsState = selectedSongMapIdsState,
            filteredSongs = filteredSongs,
            visibleSongMapIds = visibleSongMapIds,
            selectedPlaylistSongs = selectedPlaylistSongs,
        )
    }
}

fun commitLocalPlaylistReorder(
    coroutineScope: CoroutineScope,
    database: MusicDatabase,
    playlistId: String,
    browseId: String?,
    from: Int,
    to: Int,
    orderedBeforeMove: List<PlaylistSong>,
    snackbarHostState: SnackbarHostState,
    context: Context,
) {
    val movedSetVideoId = orderedBeforeMove.getOrNull(from)?.map?.setVideoId
    val successorIndex = if (from > to) to else to + 1
    val successorSetVideoId = orderedBeforeMove.getOrNull(successorIndex)?.map?.setVideoId

    coroutineScope.launch(Dispatchers.IO) {
        database.withTransaction {
            move(playlistId, from, to)
        }

        if (browseId != null && movedSetVideoId != null) {
            runCatching {
                YouTube
                    .moveSongPlaylist(
                        browseId,
                        movedSetVideoId,
                        successorSetVideoId,
                    ).getOrThrow()
            }.onFailure {
                withContext(Dispatchers.Main) {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.error_unknown),
                        withDismissAction = true,
                    )
                }
            }
        }
    }
}

fun deleteSongFromLocalPlaylist(
    coroutineScope: CoroutineScope,
    database: MusicDatabase,
    browseId: String?,
    song: PlaylistSong,
    snackbarHostState: SnackbarHostState,
    context: Context,
) {
    val map = song.map
    coroutineScope.launch(Dispatchers.IO) {
        if (browseId != null) {
            val remoteResult = removeSongFromRemotePlaylist(browseId, map)
            if (remoteResult.isFailure) {
                withContext(Dispatchers.Main) {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.error_unknown),
                        withDismissAction = true,
                    )
                }
                return@launch
            }
        }
        database.withTransaction {
            move(map.playlistId, map.position, Int.MAX_VALUE)
            delete(map.copy(position = Int.MAX_VALUE))
        }
    }
}

fun deleteSongFromLocalPlaylistSelected(
    coroutineScope: CoroutineScope,
    database: MusicDatabase,
    song: PlaylistSong,
) {
    val map = song.map
    coroutineScope.launch(Dispatchers.IO) {
        database.withTransaction {
            move(map.playlistId, map.position, Int.MAX_VALUE)
            delete(map.copy(position = Int.MAX_VALUE))
        }
    }
}

fun deleteLocalPlaylistSong(
    coroutineScope: CoroutineScope,
    database: MusicDatabase,
    browseId: String?,
    song: PlaylistSong,
    selection: Boolean,
    snackbarHostState: SnackbarHostState,
    context: Context,
) {
    if (!selection) {
        deleteSongFromLocalPlaylist(coroutineScope, database, browseId, song, snackbarHostState, context)
    } else {
        deleteSongFromLocalPlaylistSelected(coroutineScope, database, song)
    }
}

fun syncLocalPlaylist(
    coroutineScope: CoroutineScope,
    database: MusicDatabase,
    playlist: Playlist?,
    snackbarHostState: SnackbarHostState,
    context: Context,
) {
    val browseId = playlist?.playlist?.browseId
    val pId = playlist?.id
    if (browseId != null && pId != null) {
        coroutineScope.launch(Dispatchers.IO) {
            val message =
                try {
                    val page = YouTube.playlist(browseId).completed().getOrThrow()
                    if (replacePlaylistSongs(database, pId, page)) {
                        context.getString(R.string.playlist_synced)
                    } else {
                        context.getString(R.string.playlist_sync_incomplete)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to sync playlist %s", pId)
                    context.getString(R.string.playlist_sync_failed, e.syncErrorDetail(context))
                }
            withContext(Dispatchers.Main) {
                snackbarHostState.showSnackbar(message)
            }
        }
    }
}

/**
 * Makes the local playlist match [page]. A page that failed midway leaves [PlaylistPage.isComplete] false: the songs
 * it lacks were not removed on YouTube Music, so nothing changes and the result is false.
 */
internal suspend fun replacePlaylistSongs(
    database: MusicDatabase,
    playlistId: String,
    page: PlaylistPage,
): Boolean {
    if (!page.isComplete) return false
    database.withTransaction {
        clearPlaylist(playlistId)
        page.songs
            .map(SongItem::toMediaMetadata)
            .onEach { insert(it) }
            .forEachIndexed { position, song ->
                insert(
                    PlaylistSongMap(
                        songId = song.id,
                        playlistId = playlistId,
                        position = position,
                        setVideoId = song.setVideoId,
                    ),
                )
            }
    }
    return true
}

fun toggleLocalPlaylistLike(
    database: MusicDatabase,
    playlist: Playlist?,
) {
    playlist?.let { p ->
        database.transaction {
            update(p.playlist.toggleLike())
        }
    }
}

fun updateLocalPlaylistCover(
    context: Context,
    database: MusicDatabase,
    playlist: Playlist?,
    uri: Uri?,
) {
    if (uri == null) return
    val oldUriString = playlist?.playlist?.thumbnailUrl
    runCatching {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
    }
    if (!oldUriString.isNullOrBlank() && oldUriString != uri.toString()) {
        val oldUri = runCatching { Uri.parse(oldUriString) }.getOrNull()
        if (oldUri?.scheme == "content") {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    oldUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }
    val newUriString = uri.toString()
    playlist?.let { p ->
        database.query {
            update(
                p.playlist.copy(
                    thumbnailUrl = newUriString,
                    lastUpdateTime = LocalDateTime.now(),
                ),
            )
        }
    }
}

fun handleSelectionSongClick(
    index: Int,
    song: PlaylistSong,
    selection: Boolean,
    selectedSongMapIds: Set<Int>,
    mediaMetadataId: String?,
    playerConnection: PlayerConnection,
    playlistTitle: String,
    songs: List<PlaylistSong>,
    onSelectedSongMapIdsChange: (Set<Int>) -> Unit,
) {
    if (!selection) {
        if (song.song.id == mediaMetadataId) {
            playerConnection.player.togglePlayPause()
        } else {
            val startIndex = songs.indexOfFirst { it.map.id == song.map.id }.takeIf { it >= 0 } ?: index
            playerConnection.playQueue(
                ListQueue(
                    title = playlistTitle,
                    items = songs.map { it.song.toMediaItem() },
                    startIndex = startIndex,
                ),
            )
        }
    } else {
        onSelectedSongMapIdsChange(
            if (song.map.id in selectedSongMapIds) {
                selectedSongMapIds - song.map.id
            } else {
                selectedSongMapIds + song.map.id
            },
        )
    }
}

fun LazyListScope.localPlaylistSongs(
    searchState: LocalPlaylistSearchState,
    mutableSongs: List<PlaylistSong>,
    reorderableState: ReorderableLazyListState,
    lazyListState: LazyListState,
    mediaMetadataId: String?,
    isPlaying: Boolean,
    uiState: LocalPlaylistUiState,
    locked: Boolean,
    editable: Boolean,
    swipeToSongEnabled: Boolean,
    navController: NavController,
    menuState: MenuState,
    coroutineScope: CoroutineScope,
    database: MusicDatabase,
    snackbarHostState: SnackbarHostState,
    context: Context,
    playerConnection: PlayerConnection,
    haptics: YumaHaptics,
) {
    localPlaylistSongs(
        songs = if (searchState.selection || searchState.isSearching) searchState.filteredSongs else mutableSongs,
        reorderableState = reorderableState,
        lazyListState = lazyListState,
        selection = searchState.selection,
        selectedSongMapIds = searchState.selectedSongMapIds,
        mediaMetadataId = mediaMetadataId,
        isPlaying = isPlaying,
        viewCounts = uiState.viewCounts,
        sortType = uiState.sortType,
        locked = locked,
        isSearching = searchState.isSearching,
        editable = editable,
        swipeToSongEnabled = swipeToSongEnabled,
        navController = navController,
        menuState = menuState,
        playlistBrowseId = uiState.playlist?.playlist?.browseId,
        onDeleteSong = { song ->
            deleteLocalPlaylistSong(
                coroutineScope,
                database,
                uiState.playlist?.playlist?.browseId,
                song,
                searchState.selection,
                snackbarHostState,
                context,
            )
        },
        onSongClick = { index, song ->
            handleSelectionSongClick(
                index = index,
                song = song,
                selection = searchState.selection,
                selectedSongMapIds = searchState.selectedSongMapIds,
                mediaMetadataId = mediaMetadataId,
                playerConnection = playerConnection,
                playlistTitle = uiState.playlist?.playlist?.name.orEmpty(),
                songs = uiState.songs,
                onSelectedSongMapIdsChange = { searchState.selectedSongMapIds = it },
            )
        },
        onSongLongClick = { song ->
            haptics.longPress()
            if (!searchState.selection) searchState.selection = true
            searchState.selectedSongMapIds = setOf(song.map.id)
        },
        onToggleLike = { song ->
            val source =
                if (uiState.playlist?.playlist?.browseId?.startsWith("spotify:") == true) {
                    LikeSource.SPOTIFY
                } else {
                    LikeSourceResolver.resolve(
                        mediaId = song.song.id,
                        isLocal = song.song.isLocal,
                    )
                }
            val s = song.song.localToggleLike(source)
            database.query { update(s) }
            val spotifyId = if (LikeSourceResolver.isSpotifyId(s.id, s.isLocal)) s.id else null
            playerConnection.service.syncUtils.likeSong(s, source, spotifyId)
        },
    )
}

@Composable
fun rememberLocalPlaylistActions(
    playlist: Playlist?,
    songs: List<PlaylistSong>,
    playlistId: String,
    playerConnection: PlayerConnection,
    mediaMetadataId: String?,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
    context: Context,
    coroutineScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onConfirmRemove: (List<String>) -> Unit,
    onStartDownload: () -> Unit,
    onSortTypeChange: (PlaylistSongSortType) -> Unit,
    onSortDescendingChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onSongLongClick: (PlaylistSong) -> Unit = {},
    onMenu: (PlaylistSong) -> Unit = {},
): LocalPlaylistActions =
    remember(
        playlist,
        songs,
        playlistId,
        playerConnection,
        mediaMetadataId,
        database,
        context,
        coroutineScope,
        snackbarHostState,
    ) {
        LocalPlaylistActions(
            onPlay = {
                playlist?.let { p ->
                    playerConnection.playQueue(
                        ListQueue(
                            title = p.playlist.name,
                            items = songs.map { it.song.toMediaItem() },
                        ),
                    )
                }
            },
            onShuffle = {
                playlist?.let { p ->
                    playerConnection.playQueue(
                        ListQueue(
                            title = p.playlist.name,
                            items = songs.shuffled().map { it.song.toMediaItem() },
                        ),
                    )
                }
            },
            onMix = {
                playlist?.let { p ->
                    playerConnection.playQueue(
                        LocalMixQueue(
                            database = database,
                            playlistId = p.id,
                            maxMixSize = 50,
                            queueTitle = context.getString(R.string.queue_mix_from_playlist),
                        ),
                    )
                }
            },
            onSongClick = { index, song ->
                if (song.song.id == mediaMetadataId) {
                    playerConnection.player.togglePlayPause()
                } else {
                    playerConnection.playQueue(
                        ListQueue(
                            title = playlist?.playlist?.name.orEmpty(),
                            items = songs.map { it.song.toMediaItem() },
                            startIndex = songs.indexOfFirst { it.map.id == song.map.id }.takeIf { it >= 0 } ?: index,
                        ),
                    )
                }
            },
            onSongLongClick = onSongLongClick,
            onMenu = onMenu,
            onSort = { sortType, descending ->
                onSortTypeChange(sortType)
                onSortDescendingChange(descending)
            },
            onSortTypeChange = onSortTypeChange,
            onSortDescendingChange = onSortDescendingChange,
            onRefresh = onRefresh,
            onReorderCommit = { from, to ->
                commitLocalPlaylistReorder(
                    coroutineScope = coroutineScope,
                    database = database,
                    playlistId = playlistId,
                    browseId = playlist?.playlist?.browseId,
                    from = from,
                    to = to,
                    orderedBeforeMove = songs,
                    snackbarHostState = snackbarHostState,
                    context = context,
                )
            },
            onDownload = { shown ->
                onCollectionDownloadClick(
                    context = context,
                    shown = shown,
                    songIds = songs.map { it.song.id },
                    downloads = downloadUtil.downloads.value,
                    onConfirmRemove = onConfirmRemove,
                    onChooseFormat = onStartDownload,
                )
            },
            onToggleLike = {
                toggleLocalPlaylistLike(database, playlist)
            },
            onSync = {
                syncLocalPlaylist(
                    coroutineScope = coroutineScope,
                    database = database,
                    playlist = playlist,
                    snackbarHostState = snackbarHostState,
                    context = context,
                )
            },
        )
    }

@Composable
fun rememberLocalPlaylistReorderableState(
    lazyListState: LazyListState,
    headerItems: Int,
    mutableSongs: SnapshotStateList<PlaylistSong>,
    dragInfo: Pair<Int, Int>?,
    onDragInfoChange: (Pair<Int, Int>?) -> Unit,
) = rememberReorderableLazyListState(
    lazyListState = lazyListState,
    scrollThresholdPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
) { from, to ->
    if (to.index >= headerItems && from.index >= headerItems) {
        val newDragInfo =
            if (dragInfo == null) {
                (from.index - headerItems) to (to.index - headerItems)
            } else {
                dragInfo.first to (to.index - headerItems)
            }
        onDragInfoChange(newDragInfo)
        mutableSongs.move(from.index - headerItems, to.index - headerItems)
    }
}

@Composable
fun LocalPlaylistSelectionPruneEffect(
    selection: Boolean,
    visibleSongMapIds: Set<Int>,
    selectedSongMapIds: Set<Int>,
    onSelectedSongMapIdsChange: (Set<Int>) -> Unit,
) {
    LaunchedEffect(selection, visibleSongMapIds) {
        if (selection) {
            val visibleSelectedSongMapIds = selectedSongMapIds.intersect(visibleSongMapIds)
            if (visibleSelectedSongMapIds.size != selectedSongMapIds.size) {
                onSelectedSongMapIdsChange(visibleSelectedSongMapIds)
            }
        } else if (selectedSongMapIds.isNotEmpty()) {
            onSelectedSongMapIdsChange(emptySet())
        }
    }
}

/** Enquanto uma música é arrastada, a lista da tela manda; depois volta a valer a do banco. */
@Composable
fun LocalPlaylistSongsSyncEffect(
    songs: List<PlaylistSong>,
    mutableSongs: SnapshotStateList<PlaylistSong>,
    isDragging: Boolean,
) {
    LaunchedEffect(songs) {
        if (!isDragging) {
            mutableSongs.apply {
                clear()
                addAll(songs)
            }
        }
    }
}

@Composable
fun LocalPlaylistReorderEffect(
    isDragging: Boolean,
    dragInfo: Pair<Int, Int>?,
    onReorderCommit: (from: Int, to: Int) -> Unit,
    onResetDragInfo: () -> Unit,
) {
    LaunchedEffect(isDragging) {
        if (!isDragging) {
            dragInfo?.let { (from, to) ->
                onReorderCommit(from, to)
                onResetDragInfo()
            }
        }
    }
}

@Composable
fun LocalPlaylistEffects(
    searchState: LocalPlaylistSearchState,
    songs: List<PlaylistSong>,
    mutableSongs: SnapshotStateList<PlaylistSong>,
    isDragging: Boolean,
    dragInfo: Pair<Int, Int>?,
    onReorderCommit: (from: Int, to: Int) -> Unit,
    onResetDragInfo: () -> Unit,
) {
    LocalPlaylistSelectionPruneEffect(
        selection = searchState.selection,
        visibleSongMapIds = searchState.visibleSongMapIds,
        selectedSongMapIds = searchState.selectedSongMapIds,
        onSelectedSongMapIdsChange = { searchState.selectedSongMapIds = it },
    )
    LocalPlaylistSongsSyncEffect(songs, mutableSongs, isDragging)
    LocalPlaylistReorderEffect(
        isDragging = isDragging,
        dragInfo = dragInfo,
        onReorderCommit = onReorderCommit,
        onResetDragInfo = onResetDragInfo,
    )
}

fun showLocalPlaylistSelectionMenu(
    menuState: MenuState,
    selectedPlaylistSongs: List<PlaylistSong>,
    browseId: String?,
    onClearSelection: () -> Unit,
) {
    menuState.show {
        SelectionSongMenu(
            songSelection = selectedPlaylistSongs.map { it.song },
            songPosition = selectedPlaylistSongs.map { it.map },
            onDismiss = menuState::dismiss,
            clearAction = onClearSelection,
            likeSourceHint =
                if (browseId?.startsWith("spotify:") == true) {
                    LikeSource.SPOTIFY
                } else {
                    null
                },
        )
    }
}
