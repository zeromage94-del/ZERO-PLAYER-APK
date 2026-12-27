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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import java.time.LocalDateTime
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.SongSortDescendingKey
import re.muwmix.yuma.constants.SongSortType
import re.muwmix.yuma.constants.SongSortTypeKey
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.YumaSortHeader
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.longListItemAnimation
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SelectionSongMenu
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionSearch
import re.muwmix.yuma.ui.screens.collection.CollectionSelection
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.mosaicCovers
import re.muwmix.yuma.ui.screens.playlist.CachePlaylistViewModel
import re.muwmix.yuma.ui.utils.ItemWrapper
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun CachePlaylistScreen(
    navController: NavController,
    viewModel: CachePlaylistViewModel = hiltViewModel(),
) {
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val haptics = rememberYumaHaptics()
    val cacheQueueTitle = stringResource(R.string.cache_songs_queue_title)

    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val cachedSongs by viewModel.cachedSongs.collectAsStateWithLifecycle()

    val (sortType, onSortTypeChange) =
        rememberEnumPreference(
            SongSortTypeKey,
            SongSortType.CREATE_DATE,
        )
    val (sortDescending, onSortDescendingChange) = rememberPreference(SongSortDescendingKey, true)
    val hideExplicit by rememberPreference(key = HideExplicitKey, defaultValue = false)

    val wrappedSongs =
        remember(cachedSongs, sortType, sortDescending) {
            val sortedSongs =
                when (sortType) {
                    SongSortType.CREATE_DATE -> {
                        cachedSongs.sortedBy { it.song.song.dateDownload ?: LocalDateTime.MIN }
                    }

                    SongSortType.NAME -> {
                        cachedSongs.sortedBy { it.title }
                    }

                    SongSortType.ARTIST -> {
                        cachedSongs.sortedBy { item ->
                            item.artists.joinToString(separator = "") { artist -> artist.name }
                        }
                    }

                    SongSortType.PLAY_TIME -> {
                        cachedSongs.sortedBy { it.song.song.totalPlayTime }
                    }
                }.let { if (sortDescending) it.reversed() else it }

            sortedSongs.map { song -> ItemWrapper(song) }
        }.toMutableStateList()

    var selection by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(TextFieldValue()) }
    val lazyListState = rememberLazyListState()

    val selectedCount by remember(wrappedSongs) {
        derivedStateOf { wrappedSongs.count { it.isSelected } }
    }

    LaunchedEffect(selectedCount) {
        if (selection && selectedCount == 0) {
            selection = false
        }
    }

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

    val filteredSongs =
        remember(wrappedSongs, query) {
            val searchQuery = query.text.trim()
            if (searchQuery.isEmpty()) {
                wrappedSongs
            } else {
                wrappedSongs.filter { wrapper ->
                    val song = wrapper.item
                    song.title.contains(searchQuery, true) ||
                        song.artists.any { it.name.contains(searchQuery, true) }
                }
            }
        }

    fun closeSearch() {
        isSearching = false
        query = TextFieldValue()
    }

    val title = stringResource(R.string.cached_playlist)
    val visibleSongs = remember(filteredSongs) { filteredSongs.map { it.item } }

    fun openMenu() {
        menuState.show {
            SelectionSongMenu(
                songSelection = visibleSongs.map { it.song },
                onDismiss = menuState::dismiss,
                clearAction = {},
                isFromCache = true,
                onRemoveFromCache = { songs -> songs.forEach { viewModel.removeSongFromCache(it.id) } },
            )
        }
    }

    val hasSongs = visibleSongs.isNotEmpty()
    ZeroCollectionScreen(
        title = title,
        cover = visibleSongs.firstOrNull()?.thumbnailUrl ?: containerTransformCover("playlist-cached"),
        listState = lazyListState,
        isHeaderShown = !isSearching,
        itemsBeforeTracks = if (isSearching) 1 else 2,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = title,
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
                                        songSelection = wrappedSongs.filter { it.isSelected }.map { it.item.song },
                                        onDismiss = menuState::dismiss,
                                        clearAction = { selection = false },
                                        isFromCache = true,
                                        onRemoveFromCache = { songs -> songs.forEach { viewModel.removeSongFromCache(it.id) } },
                                    )
                                }
                            },
                            actions = {
                                CollectionBarButton(
                                    iconRes = R.drawable.delete,
                                    labelRes = R.string.remove_from_cache,
                                    onClick = {
                                        wrappedSongs.filter { it.isSelected }.forEach { viewModel.removeSongFromCache(it.item.id) }
                                        selection = false
                                    },
                                )
                            },
                        )
                    } else {
                        null
                    },
                actions = {
                    if (hasSongs) {
                        CollectionBarButton(R.drawable.ic_search, R.string.search, onClick = { isSearching = true })
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, ::openMenu)
                    }
                },
            )
        },
    ) {
        if (!isSearching) {
            item(key = "header") {
                ZeroCollectionHeader(
                    title = title,
                    metadata =
                        joinByBullet(
                            pluralStringResource(R.plurals.n_song, visibleSongs.size, visibleSongs.size),
                            collectionDuration(visibleSongs.sumOf { it.duration.coerceAtLeast(0) }),
                        ),
                    covers = remember(visibleSongs) { mosaicCovers(visibleSongs.map { it.thumbnailUrl }) },
                    iconRes = R.drawable.cached,
                    onPlay = {
                        playerConnection.playQueue(ListQueue(title = title, items = visibleSongs.map { it.toMediaItem() }))
                    }.takeIf { hasSongs },
                    onShuffle = {
                        playerConnection.playQueue(ListQueue(title = title, items = visibleSongs.shuffled().map { it.toMediaItem() }))
                    }.takeIf { hasSongs },
                )
            }
        }
        if (!hasSongs) {
            item(key = "empty") {
                ZeroStatePanel(
                    title = stringResource(if (isSearching) R.string.no_results_found else R.string.playlist_is_empty),
                    iconRes = if (isSearching) R.drawable.search_off else R.drawable.queue_music,
                )
            }
            return@ZeroCollectionScreen
        }
        item(key = "sortHeader") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp),
            ) {
                YumaSortHeader(
                    sortType = sortType,
                    sortDescending = sortDescending,
                    onSortTypeChange = onSortTypeChange,
                    onSortDescendingChange = onSortDescendingChange,
                    sortTypeText = { sortType ->
                        when (sortType) {
                            SongSortType.CREATE_DATE -> R.string.sort_by_create_date
                            SongSortType.NAME -> R.string.sort_by_name
                            SongSortType.ARTIST -> R.string.sort_by_artist
                            SongSortType.PLAY_TIME -> R.string.sort_by_play_time
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // Song items
        itemsIndexed(filteredSongs, key = { index, song -> "${song.item.id}_$index" }) { index, songWrapper ->
            val cachedSong = songWrapper.item
            val partiallyLabel = stringResource(R.string.partially_cached)
            val cacheStatusText =
                if (cachedSong.isFullyCached) {
                    "${cachedSong.source} • ${cachedSong.formattedSize}"
                } else {
                    "${cachedSong.source} • $partiallyLabel • ${cachedSong.formattedSize}"
                }
            YumaTrackRow(
                song = cachedSong.song,
                onClick = {
                    if (!selection) {
                        if (cachedSong.id == mediaMetadata?.id) {
                            playerConnection.player.togglePlayPause()
                        } else {
                            playerConnection.playQueue(
                                ListQueue(
                                    title = cacheQueueTitle,
                                    items = cachedSongs.map { it.toMediaItem() },
                                    startIndex = cachedSongs.indexOfFirst { it.id == cachedSong.id },
                                ),
                            )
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
                            originalSong = cachedSong.song,
                            navController = navController,
                            onDismiss = menuState::dismiss,
                            isFromCache = true,
                        )
                    }
                },
                isActive = cachedSong.id == mediaMetadata?.id,
                isPlaying = isPlaying,
                isSelected = songWrapper.isSelected && selection,
                showInLibraryIcon = true,
                isDownloaded = cachedSong.isFullyCached,
                viewCountText = cacheStatusText,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(longListItemAnimation()),
            )
        }
    }
}
