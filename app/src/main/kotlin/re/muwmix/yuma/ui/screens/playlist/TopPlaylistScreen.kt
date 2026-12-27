/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.playlist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.MyTopFilter
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.YumaSortHeader
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.longListItemAnimation
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SelectionSongMenu
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionSearch
import re.muwmix.yuma.ui.screens.collection.CollectionSelection
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.onCollectionDownloadClick
import re.muwmix.yuma.ui.screens.playlist.TopPlaylistViewModel
import re.muwmix.yuma.ui.screens.playlist.auto.AutoPlaylistHeader
import re.muwmix.yuma.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.ItemWrapper
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.sendRemoveDownloads

@Composable
fun TopPlaylistScreen(
    navController: NavController,
    viewModel: TopPlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val maxSize = viewModel.top
    val songs by viewModel.topSongs.collectAsStateWithLifecycle(null)
    val currentSongs = songs.orEmpty()

    val wrappedSongs =
        remember(songs) {
            songs?.map { item -> ItemWrapper(item) }?.toMutableStateList() ?: mutableStateListOf()
        }

    var isSearching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(TextFieldValue()) }
    var selection by remember { mutableStateOf(false) }

    if (isSearching) {
        BackHandler {
            isSearching = false
            query = TextFieldValue()
        }
    } else if (selection) {
        BackHandler {
            selection = false
        }
    }

    val sortType by viewModel.topPeriod.collectAsStateWithLifecycle()
    val name = stringResource(R.string.my_top) + " $maxSize"

    val downloadScope = rememberCoroutineScope()
    val downloadUtil = LocalDownloadUtil.current
    val database = LocalDatabase.current
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    val jobId = "top_playlist:$maxSize"
    val seeds = { currentSongs.mapIndexed { index, song -> DownloadTrackSeed.of(song, trackNumber = index + 1) } }

    fun closeSearch() {
        isSearching = false
        query = TextFieldValue()
    }

    val filteredSongs =
        remember(wrappedSongs, query) {
            val searchQuery = query.text.trim()
            if (searchQuery.isEmpty()) {
                wrappedSongs
            } else {
                wrappedSongs.filter { wrapper ->
                    val song = wrapper.item
                    song.song.title.contains(searchQuery, true) ||
                        song.artists.any { it.name.contains(searchQuery, true) }
                }
            }
        }

    val lazyListState = rememberLazyListState()

    fun openMenu() {
        menuState.show {
            SelectionSongMenu(songSelection = currentSongs, onDismiss = menuState::dismiss, clearAction = {})
        }
    }

    val selectedCount = wrappedSongs.count { it.isSelected }
    ZeroCollectionScreen(
        title = name,
        cover = currentSongs.firstOrNull()?.song?.thumbnailUrl ?: containerTransformCover("playlist-$maxSize"),
        listState = lazyListState,
        isHeaderShown = !isSearching,
        itemsBeforeTracks = if (isSearching) 1 else 2,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = name,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
                search =
                    if (isSearching) {
                        CollectionSearch(query.text, onQueryChange = { query = TextFieldValue(it) }, onClose = ::closeSearch)
                    } else {
                        null
                    },
                selection =
                    if (selection) {
                        CollectionSelection(
                            count = selectedCount,
                            isAllSelected = selectedCount == wrappedSongs.size,
                            onClose = { selection = false },
                            onToggleAll = {
                                val select = selectedCount != wrappedSongs.size
                                wrappedSongs.forEach { it.isSelected = select }
                            },
                            onMenu = {
                                menuState.show {
                                    SelectionSongMenu(
                                        songSelection = wrappedSongs.filter { it.isSelected }.map { it.item },
                                        onDismiss = menuState::dismiss,
                                        clearAction = { selection = false },
                                    )
                                }
                            },
                        )
                    } else {
                        null
                    },
                actions = {
                    if (currentSongs.isNotEmpty()) {
                        CollectionBarButton(R.drawable.ic_search, R.string.search, onClick = { isSearching = true })
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, ::openMenu)
                    }
                },
            )
        },
    ) {
        if (songs == null) {
            item(key = "loading") { CollectionSkeleton() }
            return@ZeroCollectionScreen
        }
        if (!isSearching) {
            item(key = "header") {
                AutoPlaylistHeader(
                    title = name,
                    songs = currentSongs,
                    iconRes = R.drawable.trending_up,
                    jobId = jobId,
                    onPlay = { playerConnection.playQueue(ListQueue(title = name, items = currentSongs.map { it.toMediaItem() })) },
                    onShuffle = {
                        playerConnection.playQueue(ListQueue(title = name, items = currentSongs.shuffled().map { it.toMediaItem() }))
                    },
                    onDownload = { shown ->
                        onCollectionDownloadClick(
                            context = context,
                            shown = shown,
                            songIds = currentSongs.map { it.id },
                            downloads = downloadUtil.downloads.value,
                            onConfirmRemove = { pendingRemoveIds = it },
                            onChooseFormat = {
                                downloadLauncher.open(scope = downloadScope, jobId = jobId, name = name, loadSeeds = { seeds() })
                            },
                        )
                    },
                    onResumeDownload =
                        currentSongs.takeIf { it.isNotEmpty() }?.let {
                            { format ->
                                PlaylistDownloadCoordinator.startSeeds(
                                    context = context,
                                    database = database,
                                    playlistId = jobId,
                                    seeds = seeds(),
                                    alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                    format = format,
                                    playlistTitle = name,
                                )
                            }
                        },
                )
            }
        }

        // Fica mesmo sem músicas: a semana pode estar vazia e o ano não.
        item(key = "sortHeader") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp),
            ) {
                YumaSortHeader(
                    sortType = sortType,
                    sortDescending = false,
                    onSortTypeChange = {
                        viewModel.topPeriod.value = it
                    },
                    onSortDescendingChange = {},
                    sortTypeText = { sortType ->
                        when (sortType) {
                            MyTopFilter.ALL_TIME -> R.string.all_time
                            MyTopFilter.DAY -> R.string.past_24_hours
                            MyTopFilter.WEEK -> R.string.past_week
                            MyTopFilter.MONTH -> R.string.past_month
                            MyTopFilter.YEAR -> R.string.past_year
                        }
                    },
                    modifier = Modifier.weight(1f),
                    showDescending = false,
                )
            }
        }

        if (filteredSongs.isEmpty()) {
            item(key = "empty") {
                ZeroStatePanel(
                    title = stringResource(if (isSearching) R.string.no_results_found else R.string.playlist_is_empty),
                    iconRes = if (isSearching) R.drawable.search_off else R.drawable.queue_music,
                )
            }
        }

        itemsIndexed(
            items = filteredSongs,
            key = { index, song -> "${song.item.id}_$index" },
        ) { index, songWrapper ->
            YumaTrackRow(
                song = songWrapper.item,
                onClick = {
                    if (!selection) {
                        if (songWrapper.item.song.id == mediaMetadata?.id) {
                            playerConnection.player.togglePlayPause()
                        } else {
                            // The queue is the list on screen (search filter included), so the
                            // clicked row's index is the start index; no lookup that can give -1.
                            val visibleSongs = filteredSongs.map { it.item }
                            if (visibleSongs.isNotEmpty()) {
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = name,
                                        items = visibleSongs.map { it.toMediaItem() },
                                        startIndex = index.coerceIn(visibleSongs.indices),
                                    ),
                                )
                            }
                        }
                    } else {
                        songWrapper.isSelected = !songWrapper.isSelected
                    }
                },
                onLongClick = {
                    haptics.longPress()
                    if (!selection) {
                        selection = true
                        wrappedSongs.forEach { it.isSelected = false }
                        songWrapper.isSelected = true
                    }
                },
                onMenuClick = {
                    menuState.show {
                        SongMenu(
                            originalSong = songWrapper.item,
                            navController = navController,
                            onDismiss = menuState::dismiss,
                        )
                    }
                },
                albumIndex = index + 1,
                isActive = songWrapper.item.song.id == mediaMetadata?.id,
                isPlaying = isPlaying,
                showInLibraryIcon = true,
                isSelected = songWrapper.isSelected && selection,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(longListItemAnimation()),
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
