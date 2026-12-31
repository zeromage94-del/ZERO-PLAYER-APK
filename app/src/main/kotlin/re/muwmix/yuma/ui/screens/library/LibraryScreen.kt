/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.ChipSortTypeKey
import re.muwmix.yuma.constants.LibraryFilter
import re.muwmix.yuma.constants.ShowTagsInLibraryKey
import re.muwmix.yuma.ui.component.TagsManagementDialog
import re.muwmix.yuma.ui.component.CreatePlaylistDialog
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.scaffold.BindHeaderScroll
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/** Pedidos da barra do topo, guardados na entrada da Biblioteca na pilha de navegação. */
internal const val LIBRARY_SEARCH_KEY = "librarySearch"
internal const val LIBRARY_CREATE_PLAYLIST_KEY = "libraryCreatePlaylist"
private const val SCROLL_TO_TOP_KEY = "scrollToTop"

internal enum class LibraryPage(
    @param:StringRes val labelRes: Int,
) {
    ALL(R.string.library_filter_everything),
    PLAYLISTS(R.string.playlists),
    ALBUMS(R.string.albums),
    ARTISTS(R.string.artists),
    SONGS(R.string.songs),
    FOR_YOU(R.string.library_filter_for_you),
}

/** Página que corresponde ao "filtro padrão" escolhido em Configurações > Aparência. */
internal fun LibraryFilter.toPage(): LibraryPage =
    when (this) {
        LibraryFilter.LIBRARY -> LibraryPage.ALL
        LibraryFilter.PLAYLISTS, LibraryFilter.SPOTIFY -> LibraryPage.PLAYLISTS
        LibraryFilter.ALBUMS -> LibraryPage.ALBUMS
        LibraryFilter.ARTISTS -> LibraryPage.ARTISTS
        LibraryFilter.SONGS -> LibraryPage.SONGS
    }

@Composable
fun LibraryScreen(
    navController: NavController,
    savedStateHandle: SavedStateHandle,
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val defaultFilter by rememberEnumPreference(ChipSortTypeKey, LibraryFilter.LIBRARY)
    val pagerState = rememberPagerState(initialPage = defaultFilter.toPage().ordinal) { LibraryPage.entries.size }
    val currentPage = LibraryPage.entries[pagerState.currentPage]

    // Só quando a preferência muda: voltar de um álbum tem de cair na página de onde se saiu.
    var appliedDefault by rememberSaveable { mutableStateOf(defaultFilter.name) }
    LaunchedEffect(defaultFilter) {
        if (appliedDefault != defaultFilter.name) {
            appliedDefault = defaultFilter.name
            pagerState.scrollToPage(defaultFilter.toPage().ordinal)
        }
    }

    val scrollToTop by savedStateHandle.getStateFlow(SCROLL_TO_TOP_KEY, false).collectAsStateWithLifecycle()
    var scrollSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(scrollToTop) {
        if (scrollToTop) {
            scrollSignal++
            savedStateHandle[SCROLL_TO_TOP_KEY] = false
        }
    }

    val isSearching by savedStateHandle.getStateFlow(LIBRARY_SEARCH_KEY, false).collectAsStateWithLifecycle()
    var searchText by rememberSaveable { mutableStateOf("") }
    val query = if (isSearching) searchText else ""
    // "Para você" não é uma lista de nomes: a busca começa em "Tudo".
    LaunchedEffect(isSearching) {
        if (isSearching && currentPage == LibraryPage.FOR_YOU) pagerState.scrollToPage(LibraryPage.ALL.ordinal)
    }
    val closeSearch = {
        searchText = ""
        savedStateHandle[LIBRARY_SEARCH_KEY] = false
    }

    val isCreating by savedStateHandle.getStateFlow(LIBRARY_CREATE_PLAYLIST_KEY, false).collectAsStateWithLifecycle()
    if (isCreating) {
        CreatePlaylistDialog(onDismiss = { savedStateHandle[LIBRARY_CREATE_PLAYLIST_KEY] = false })
    }

    val (showTags) = rememberPreference(ShowTagsInLibraryKey, defaultValue = true)
    val (selectedTagIds, onSelectedTagIdsChange) = rememberPlaylistTagFilterState(database)
    val allTags by remember(database) { database.allTags() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var isManagingTags by rememberSaveable { mutableStateOf(false) }
    if (isManagingTags) TagsManagementDialog(onDismiss = { isManagingTags = false })

    BindHeaderScroll(
        connection = scrollBehavior?.nestedScrollConnection,
        hasCollapsibleHeader = false,
        progressProvider = { 0f },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(top = AppBarHeight),
    ) {
        if (isSearching) {
            LibrarySearchField(
                text = searchText,
                hint = stringResource(R.string.library_search_hint),
                onTextChange = { searchText = it },
                onClose = closeSearch,
            )
        }
        LibraryPageChips(
            selected = currentPage,
            onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page.ordinal) } },
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { index ->
            when (LibraryPage.entries[index]) {
                LibraryPage.ALL -> LibraryAllPage(navController, query, scrollSignal)
                LibraryPage.PLAYLISTS ->
                    LibraryPlaylistsPage(
                        navController = navController,
                        query = query,
                        scrollSignal = scrollSignal,
                        tags =
                            if (showTags) {
                                LibraryTagFilter(
                                    all = allTags,
                                    selectedIds = selectedTagIds,
                                    onSelectedChange = onSelectedTagIdsChange,
                                    onManage = { isManagingTags = true },
                                )
                            } else {
                                null
                            },
                    )
                LibraryPage.ALBUMS -> LibraryAlbumsPage(navController, query, scrollSignal)
                LibraryPage.ARTISTS -> LibraryArtistsPage(navController, query, scrollSignal)
                LibraryPage.SONGS -> LibrarySongsPage(navController, query, scrollSignal)
                LibraryPage.FOR_YOU -> LibraryForYouPage(navController, scrollSignal)
            }
        }
    }
}

@Composable
private fun LibraryPageChips(selected: LibraryPage, onSelect: (LibraryPage) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(selected) { listState.animateScrollToItem((selected.ordinal - 1).coerceAtLeast(0)) }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
    ) {
        items(LibraryPage.entries, key = { it.name }) { page ->
            YumaChip(
                label = stringResource(page.labelRes),
                selected = page == selected,
                onClick = { onSelect(page) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics { this.selected = page == selected },
            )
        }
    }
}
