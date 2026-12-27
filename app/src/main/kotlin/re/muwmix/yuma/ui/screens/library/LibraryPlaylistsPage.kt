/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LibraryGridViewKey
import re.muwmix.yuma.constants.PlaylistSortDescendingKey
import re.muwmix.yuma.constants.PlaylistSortType
import re.muwmix.yuma.constants.PlaylistSortTypeKey
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.TagEntity
import re.muwmix.yuma.extensions.move
import re.muwmix.yuma.spotify.SpotifyLibraryViewModel
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

/** Página "Playlists": as do app e as da conta do Spotify, com ordem própria, ocultas e tags. */
@Composable
internal fun LibraryPlaylistsPage(
    navController: NavController,
    query: String,
    scrollSignal: Int,
    tags: LibraryTagFilter?,
    viewModel: LibraryPlaylistsViewModel = hiltViewModel(),
    spotifyViewModel: SpotifyLibraryViewModel = hiltViewModel(),
) {
    val database = LocalDatabase.current
    val isSpotifyActive = rememberIsSpotifyActive()
    val actions = rememberLibraryActions(navController)
    val nowPlaying = rememberLibraryNowPlaying()
    val playSpotifyLiked = rememberPlaySpotifyLiked()
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollSignal, gridState)

    var sortType by rememberEnumPreference(PlaylistSortTypeKey, PlaylistSortType.CUSTOM)
    var isDescending by rememberPreference(PlaylistSortDescendingKey, true)
    var isGridView by rememberPreference(LibraryGridViewKey, false)
    var isLocked by rememberSaveable { mutableStateOf(true) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf(PlaylistSourceFilter.ALL) }

    val playlists by viewModel.allPlaylists.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val spotifyPlaylists by spotifyViewModel.sortedPlaylists.collectAsStateWithLifecycle()
    val spotifyLikedTotal by spotifyViewModel.likedSongsTotal.collectAsStateWithLifecycle()
    val selectedTagIds = tags?.selectedIds.orEmpty()
    // Nulo enquanto as tags não foram lidas: até lá a lista não pode dizer que está vazia.
    val taggedPlaylistIds: List<String>? by remember(selectedTagIds) {
        database.playlistIdsByTags(selectedTagIds.toList())
    }.collectAsStateWithLifecycle(initialValue = null)

    val appPlaylists =
        remember(playlists, selectedTagIds, taggedPlaylistIds, showHidden, query, source) {
            if (source == PlaylistSourceFilter.SPOTIFY) {
                emptyList()
            } else {
                withoutSpotifyMirrorsOfCopies(playlists.filter { showHidden || !it.playlist.isHidden }) { it.playlist }
                    .filter { playlist ->
                        val name = playlist.playlist.name
                        !name.contains("episode", ignoreCase = true) &&
                            matchesPlaylistQuery(name, query) &&
                            (selectedTagIds.isEmpty() || playlist.id in taggedPlaylistIds.orEmpty())
                    }
            }
        }
    val accountPlaylists =
        remember(isSpotifyActive, spotifyPlaylists, playlists, source, query, selectedTagIds) {
            if (!isSpotifyActive || selectedTagIds.isNotEmpty()) {
                emptyList()
            } else {
                visibleSpotifyLibraryPlaylists(
                    playlists = spotifyPlaylists,
                    filter = source,
                    query = query,
                    copiedSpotifyIds = copiedSpotifyPlaylistIds(playlists.map { it.playlist }),
                )
            }
        }
    val showSpotifyLiked =
        isSpotifyActive &&
            source != PlaylistSourceFilter.APP &&
            selectedTagIds.isEmpty() &&
            matchesPlaylistQuery(stringResource(R.string.spotify_liked_songs), query)

    // Cópia que acompanha o dedo; só vai para o banco quando a playlist é solta.
    val draggable = remember { mutableStateListOf<Playlist>() }
    var hasPendingOrder by remember { mutableStateOf(false) }
    LaunchedEffect(appPlaylists) {
        draggable.clear()
        draggable.addAll(appPlaylists)
    }
    val reorderState =
        rememberReorderableLazyGridState(
            lazyGridState = gridState,
            scrollThresholdPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
        ) { from, to ->
            val fromIndex = draggable.indexOfFirst { LibraryEntry.AppPlaylist(it).key == from.key }
            val toIndex = draggable.indexOfFirst { LibraryEntry.AppPlaylist(it).key == to.key }
            if (fromIndex >= 0 && toIndex >= 0) {
                draggable.move(fromIndex, toIndex)
                hasPendingOrder = true
            }
        }
    LaunchedEffect(reorderState.isAnyItemDragging) {
        if (!reorderState.isAnyItemDragging && hasPendingOrder) {
            viewModel.updateCustomPlaylistOrder(
                mergeVisiblePlaylistOrder(currentOrder = playlists, visibleOrder = draggable),
            )
            hasPendingOrder = false
        }
    }
    val isCustomOrder = sortType == PlaylistSortType.CUSTOM
    // Arrastar com busca ou filtro ligados reordenaria uma lista parcial: só na lista inteira.
    val canDrag =
        isCustomOrder && !isLocked && !isGridView && query.isBlank() && source == PlaylistSourceFilter.ALL && selectedTagIds.isEmpty()

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = viewModel::sync,
        modifier = Modifier.fillMaxSize(),
    ) {
        LibraryGrid(isGridView = isGridView, state = gridState) { layout ->
            if (isSpotifyActive || tags != null) {
                wideItem("library_chips", layout) {
                    PlaylistChips(
                        source = source,
                        onSourceChange = { source = it },
                        showSources = isSpotifyActive,
                        tags = tags,
                        margin = layout.margin,
                    )
                }
            }
            wideItem("library_controls", layout) {
                LibraryControls(
                    sortLabel = sortType.label(),
                    options =
                        PlaylistSortType.entries.map { option ->
                            LibrarySortOption(option.label(), option == sortType) {
                                sortType = option
                                if (option == PlaylistSortType.NAME) isDescending = false
                            }
                        },
                    margin = layout.margin,
                ) {
                    if (isCustomOrder) {
                        if (!isGridView) {
                            LibraryToolButton(
                                iconRes = if (isLocked) R.drawable.lock else R.drawable.lock_open,
                                label = stringResource(if (isLocked) R.string.library_unlock_order else R.string.library_lock_order),
                                onClick = { isLocked = !isLocked },
                                isOn = !isLocked,
                            )
                        }
                    } else {
                        LibrarySortDirectionButton(isDescending) { isDescending = it }
                    }
                    LibraryToolButton(
                        iconRes = R.drawable.visibility_off,
                        label = stringResource(R.string.show_hidden_playlists),
                        onClick = { showHidden = !showHidden },
                        isOn = showHidden,
                    )
                    LibraryViewModeButton(isGridView) { isGridView = it }
                }
            }
            if (showSpotifyLiked) {
                wideItem("spotify_liked_songs", layout) {
                    SpotifyLikedItem(
                        total = spotifyLikedTotal,
                        layout = layout,
                        nowPlaying = nowPlaying,
                        onOpen = { navController.navigate("spotify_liked_songs") },
                        onPlay = playSpotifyLiked,
                    )
                }
            }
            items(
                items = (if (isCustomOrder) draggable else appPlaylists).map(LibraryEntry::AppPlaylist),
                key = { it.key },
                contentType = { "library_entry" },
            ) { entry ->
                ReorderableItem(reorderState, key = entry.key) { isDragging ->
                    LibraryEntryItem(
                        entry = entry,
                        layout = layout,
                        nowPlaying = nowPlaying,
                        actions = actions,
                        modifier =
                            if (isDragging) {
                                Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            } else {
                                Modifier
                            },
                        trailing =
                            if (canDrag) {
                                {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .draggableHandle()
                                            .size(48.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.drag_handle),
                                            contentDescription = stringResource(R.string.library_drag_handle),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                    )
                }
            }
            items(
                items = accountPlaylists.map(LibraryEntry::AccountPlaylist),
                key = { it.key },
                contentType = { "library_entry" },
            ) { entry ->
                LibraryEntryItem(entry, layout, nowPlaying, actions)
            }
            val isEmpty = appPlaylists.isEmpty() && accountPlaylists.isEmpty() && !showSpotifyLiked
            if (isEmpty && (selectedTagIds.isEmpty() || taggedPlaylistIds != null)) {
                emptyItem(
                    layout = layout,
                    query = query,
                    iconRes = R.drawable.queue_music,
                    titleRes = R.string.no_playlists_yet,
                    detailRes = R.string.library_playlists_empty_detail,
                )
            }
        }
    }
}

@Composable
private fun PlaylistSortType.label(): String =
    stringResource(
        when (this) {
            PlaylistSortType.CREATE_DATE -> R.string.recently_added
            PlaylistSortType.NAME -> R.string.sort_by_name
            PlaylistSortType.SONG_COUNT -> R.string.tracks_count_label
            PlaylistSortType.LAST_UPDATED -> R.string.recently_updated
            PlaylistSortType.CUSTOM -> R.string.custom_order
        },
    )

/** Filtro por tags das playlists, ligado em Configurações > Aparência. */
@Immutable
internal class LibraryTagFilter(
    val all: List<TagEntity>,
    val selectedIds: Set<String>,
    val onSelectedChange: (Set<String>) -> Unit,
    val onManage: () -> Unit,
)

/** Origem e tags na mesma linha de chips. */
@Composable
private fun PlaylistChips(
    source: PlaylistSourceFilter,
    onSourceChange: (PlaylistSourceFilter) -> Unit,
    showSources: Boolean,
    tags: LibraryTagFilter?,
    margin: Dp,
) {
    val selectedTagIds = tags?.selectedIds.orEmpty()
    LazyRow(
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        item(key = "all") {
            YumaChip(
                label = stringResource(R.string.library_filter_all),
                selected = source == PlaylistSourceFilter.ALL && selectedTagIds.isEmpty(),
                onClick = {
                    onSourceChange(PlaylistSourceFilter.ALL)
                    tags?.onSelectedChange?.invoke(emptySet())
                },
                modifier = Modifier.minimumInteractiveComponentSize(),
            )
        }
        if (showSources) {
            items(listOf(PlaylistSourceFilter.APP, PlaylistSourceFilter.SPOTIFY), key = { it.name }) { option ->
                YumaChip(
                    label =
                        stringResource(
                            if (option == PlaylistSourceFilter.APP) R.string.playlists_filter_app else R.string.spotify_integration,
                        ),
                    selected = source == option,
                    onClick = { onSourceChange(if (source == option) PlaylistSourceFilter.ALL else option) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                )
            }
        }
        if (tags != null) {
            items(tags.all, key = TagEntity::id) { tag ->
                val isSelected = tag.id in selectedTagIds
                val dotColor =
                    remember(tag.color) { runCatching { Color(tag.color.toColorInt()) }.getOrNull() }
                        ?: MaterialTheme.colorScheme.onSurfaceVariant
                YumaChip(
                    label = tag.name,
                    selected = isSelected,
                    onClick = { tags.onSelectedChange(if (isSelected) selectedTagIds - tag.id else selectedTagIds + tag.id) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                    leadingIcon = {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    },
                )
            }
            item(key = "manage_tags") {
                YumaChip(
                    label = stringResource(R.string.manage_tags),
                    selected = false,
                    onClick = tags.onManage,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                    leadingIcon = {
                        Icon(painterResource(R.drawable.add), contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                )
            }
        }
    }
}
