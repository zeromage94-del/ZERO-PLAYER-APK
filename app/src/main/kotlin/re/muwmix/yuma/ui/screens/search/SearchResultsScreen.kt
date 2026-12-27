/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.screens.library.LibraryActions
import re.muwmix.yuma.ui.screens.library.LibraryControls
import re.muwmix.yuma.ui.screens.library.LibraryEmpty
import re.muwmix.yuma.ui.screens.library.LibraryGrid
import re.muwmix.yuma.ui.screens.library.LibraryLayout
import re.muwmix.yuma.ui.screens.library.LibraryNowPlaying
import re.muwmix.yuma.ui.screens.library.LibrarySectionTitle
import re.muwmix.yuma.ui.screens.library.LibrarySortOption
import re.muwmix.yuma.ui.screens.library.rememberIsSpotifyActive
import re.muwmix.yuma.ui.screens.library.rememberLibraryActions
import re.muwmix.yuma.ui.screens.library.rememberLibraryNowPlaying
import re.muwmix.yuma.ui.screens.library.rememberSongListPlayer
import re.muwmix.yuma.ui.screens.library.wideItem

private const val LIBRARY_PREVIEW = 5
private const val YOUTUBE_PREVIEW = 6
private const val LIST_SKELETON_ROWS = 8
internal const val SPOTIFY_OVERVIEW_SIZE = 5

/**
 * Uma busca só: primeiro o que já é do usuário, depois YouTube Music e Spotify, cada um no seu bloco. O campo fica
 * por cima, na barra do topo do app.
 */
@Composable
internal fun SearchResultsScreen(
    navController: NavController,
    viewModel: OnlineSearchViewModel = hiltViewModel(),
    spotifyViewModel: SpotifySearchViewModel = hiltViewModel(),
    libraryViewModel: LibrarySearchViewModel = hiltViewModel(),
) {
    val isSpotifyActive = rememberIsSpotifyActive()
    val selectedTab by viewModel.tab.collectAsStateWithLifecycle()
    val tab = if (selectedTab == SearchTab.SPOTIFY && !isSpotifyActive) SearchTab.ALL else selectedTab

    LaunchedEffect(viewModel) { libraryViewModel.search(viewModel.query) }
    LaunchedEffect(isSpotifyActive) { if (isSpotifyActive) spotifyViewModel.overview.start() }

    val foundHits by libraryViewModel.hits.collectAsStateWithLifecycle()
    val hits = remember(foundHits, isSpotifyActive) { foundHits?.visibleHits(isSpotifyActive) }
    val rows =
        SearchRows(
            nowPlaying = rememberLibraryNowPlaying(),
            playing = LocalPlayerConnection.current?.mediaMetadata?.collectAsStateWithLifecycle()?.value,
            actions = rememberSearchActions(navController),
            libraryActions = rememberLibraryActions(navController),
        )
    val insets = LocalPlayerAwareWindowInsets.current

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(insets.only(WindowInsetsSides.Top)),
    ) {
        ChipRow(
            options = SearchTab.entries.filter { it != SearchTab.SPOTIFY || isSpotifyActive },
            selected = tab,
            label = { it.labelRes },
            onSelect = viewModel::selectTab,
            modifier = Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal)),
        )
        when (tab) {
            SearchTab.ALL -> EverythingPage(viewModel, spotifyViewModel.takeIf { isSpotifyActive }, hits, rows)
            SearchTab.LIBRARY -> LibraryHitsPage(viewModel.query, hits, rows)
            SearchTab.YOUTUBE -> YouTubePage(viewModel, rows)
            SearchTab.SPOTIFY -> SpotifyPage(viewModel.query, spotifyViewModel, rows)
        }
    }
}

/** O que toda linha de resultado precisa saber: o que toca agora e o que cada toque faz. */
@Immutable
private class SearchRows(
    val nowPlaying: LibraryNowPlaying,
    val playing: MediaMetadata?,
    val actions: SearchActions,
    val libraryActions: LibraryActions,
)

/** Um resumo de cada fonte. Cada bloco tem lugar certo desde o começo, então nada muda de posição ao carregar. */
@Composable
private fun EverythingPage(
    viewModel: OnlineSearchViewModel,
    spotifyViewModel: SpotifySearchViewModel?,
    hits: List<LibraryHit>?,
    rows: SearchRows,
) {
    val youTubePager = viewModel.results(YouTubeSearchType.TOP)
    val youTube by youTubePager.results.collectAsStateWithLifecycle()
    val spotify = spotifyViewModel?.overview?.results?.collectAsStateWithLifecycle()?.value
    val library = remember(hits) { hits.orEmpty().preview(LIBRARY_PREVIEW) }
    val songs = remember(library) { library.songs() }
    val playSongs = rememberSongListPlayer(songs)

    LibraryGrid(isGridView = false) { layout ->
        if (hits == null) {
            // O banco responde em instantes. Sem esperar por ele, o bloco da biblioteca entraria acima do que já se vê.
            wideItem("everything_loading", layout) { SearchSkeleton(LIST_SKELETON_ROWS) }
            return@LibraryGrid
        }
        if (library.isEmpty() && youTube.isEmptyAnswer() && (spotify == null || spotify.isEmptyAnswer())) {
            nothingFound(viewModel.query, layout)
            return@LibraryGrid
        }
        if (library.isNotEmpty()) {
            val hasMore = hits.size > library.size
            blockTitle("library", R.string.search_in_library, layout, { viewModel.selectTab(SearchTab.LIBRARY) }.takeIf { hasMore })
            items(library, key = { "library:${it.key}" }, contentType = { "library" }) { hit ->
                LibraryHitRow(hit, layout, rows.nowPlaying, rows.libraryActions) { playSongs(songs.indexOf(it)) }
            }
        }
        sourceBlock(
            source = SearchTab.YOUTUBE,
            layout = layout,
            results = youTube,
            limit = YOUTUBE_PREVIEW,
            keyOf = YTItem::id,
            onSeeAll = { viewModel.selectTab(SearchTab.YOUTUBE) },
            onRetry = youTubePager::start,
        ) { item -> YouTubeResultRow(item, layout.margin, rows.nowPlaying, rows.actions) }
        if (spotifyViewModel != null && spotify != null) {
            sourceBlock(
                source = SearchTab.SPOTIFY,
                layout = layout,
                results = spotify,
                limit = SPOTIFY_OVERVIEW_SIZE,
                keyOf = SpotifyFound::key,
                onSeeAll = { viewModel.selectTab(SearchTab.SPOTIFY) },
                onRetry = spotifyViewModel.overview::start,
            ) { found -> SpotifyResultRow(found, layout.margin, rows.playing, rows.nowPlaying, rows.actions) }
        }
    }
}

@Composable
private fun LibraryHitsPage(query: String, hits: List<LibraryHit>?, rows: SearchRows) {
    val songs = remember(hits) { hits.orEmpty().songs() }
    val playSongs = rememberSongListPlayer(songs)
    val shown = hits ?: return
    LibraryGrid(isGridView = false) { layout ->
        items(shown, key = { it.key }, contentType = { "library" }) { hit ->
            LibraryHitRow(hit, layout, rows.nowPlaying, rows.libraryActions) { playSongs(songs.indexOf(it)) }
        }
        if (shown.isEmpty()) nothingFound(query, layout)
    }
}

@Composable
private fun YouTubePage(viewModel: OnlineSearchViewModel, rows: SearchRows) {
    val type by viewModel.type.collectAsStateWithLifecycle()
    val chosenSort by viewModel.sort.collectAsStateWithLifecycle()
    val sort = if (type.canSortByViews) chosenSort else OnlineSearchSort.DEFAULT
    val pager = viewModel.results(type)
    val results by pager.results.collectAsStateWithLifecycle()
    val shown =
        remember(results, sort) {
            (results as? SearchResults.Ready)?.let { it.copy(items = it.items.sortedFor(sort)) } ?: results
        }
    val sortOptions =
        OnlineSearchSort.entries.map { option ->
            LibrarySortOption(stringResource(option.labelRes), option == sort) { viewModel.selectSort(option) }
        }

    // Cada tipo é outra lista: começa do topo.
    key(type) {
        LibraryGrid(isGridView = false) { layout ->
            wideItem("search_types", layout) {
                ChipRow(YouTubeSearchType.entries, type, { it.labelRes }, viewModel::selectType)
            }
            if (type.canSortByViews) {
                wideItem("search_sort", layout) {
                    LibraryControls(sortLabel = stringResource(sort.labelRes), options = sortOptions, margin = layout.margin) {}
                }
            }
            sourceList(SearchTab.YOUTUBE, viewModel.query, layout, shown, YTItem::id, pager::start, pager::loadMore) { item ->
                YouTubeResultRow(
                    item = item,
                    margin = layout.margin,
                    nowPlaying = rows.nowPlaying,
                    actions = rows.actions,
                    showViews = sort == OnlineSearchSort.VIEWS || type == YouTubeSearchType.VIDEOS,
                )
            }
        }
    }
}

@Composable
private fun SpotifyPage(query: String, viewModel: SpotifySearchViewModel, rows: SearchRows) {
    val type by viewModel.type.collectAsStateWithLifecycle()
    val pager = viewModel.results(type)
    val results by pager.results.collectAsStateWithLifecycle()
    LaunchedEffect(pager) { pager.start() }

    key(type) {
        LibraryGrid(isGridView = false) { layout ->
            wideItem("search_types", layout) {
                ChipRow(SpotifySearchType.entries, type, { it.labelRes }, viewModel::selectType)
            }
            sourceList(SearchTab.SPOTIFY, query, layout, results, SpotifyFound::key, pager::start, pager::loadMore) { found ->
                SpotifyResultRow(found, layout.margin, rows.playing, rows.nowPlaying, rows.actions)
            }
        }
    }
}

private fun SearchResults<*>.isEmptyAnswer(): Boolean = this is SearchResults.Ready && items.isEmpty()

/** O bloco de uma fonte em "Tudo", com carregamento, vazio e falha próprios. */
private fun <T> LazyGridScope.sourceBlock(
    source: SearchTab,
    layout: LibraryLayout,
    results: SearchResults<T>,
    limit: Int,
    keyOf: (T) -> String,
    onSeeAll: () -> Unit,
    onRetry: () -> Unit,
    row: @Composable (T) -> Unit,
) {
    val hasItems = results is SearchResults.Ready && results.items.isNotEmpty()
    blockTitle(source.name, source.labelRes, layout, onSeeAll.takeIf { hasItems })
    when (results) {
        SearchResults.Loading -> wideItem("${source.name}_loading", layout) { SearchSkeleton(limit) }
        SearchResults.Failed -> wideItem("${source.name}_failed", layout) { SourceFailed(source, layout.margin, onRetry) }
        is SearchResults.Ready -> {
            items(results.items.take(limit), key = { "${source.name}:${keyOf(it)}" }, contentType = { "result" }) { row(it) }
            if (!hasItems) wideItem("${source.name}_empty", layout) { SourceEmpty(layout.margin) }
        }
    }
}

/** A lista completa de uma fonte, que carrega mais ao chegar no fim. */
private fun <T> LazyGridScope.sourceList(
    source: SearchTab,
    query: String,
    layout: LibraryLayout,
    results: SearchResults<T>,
    keyOf: (T) -> String,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    row: @Composable (T) -> Unit,
) {
    when (results) {
        SearchResults.Loading -> wideItem("list_loading", layout) { SearchSkeleton(LIST_SKELETON_ROWS) }
        SearchResults.Failed -> wideItem("list_failed", layout) { SourceFailed(source, layout.margin, onRetry) }
        is SearchResults.Ready -> {
            if (results.items.isEmpty()) {
                nothingFound(query, layout)
                return
            }
            items(results.items, key = { keyOf(it) }, contentType = { "result" }) { row(it) }
            when {
                results.hasMoreFailed -> wideItem("list_more_failed", layout) { SourceFailed(source, layout.margin, onLoadMore) }
                results.next != null ->
                    wideItem("list_more", layout) {
                        LaunchedEffect(results.next) { onLoadMore() }
                        SearchSkeleton(rows = 2)
                    }
            }
        }
    }
}

private fun LazyGridScope.blockTitle(
    key: String,
    @StringRes titleRes: Int,
    layout: LibraryLayout,
    onSeeAll: (() -> Unit)?,
) {
    wideItem("${key}_title", layout) {
        LibrarySectionTitle(stringResource(titleRes), layout.margin, Modifier.padding(top = 8.dp)) {
            if (onSeeAll != null) SearchTextButton(stringResource(R.string.see_all), onSeeAll)
        }
    }
}

private fun LazyGridScope.nothingFound(query: String, layout: LibraryLayout) {
    wideItem("nothing_found", layout) {
        LibraryEmpty(R.drawable.search_off, stringResource(R.string.library_search_empty, query.trim()), null)
    }
}

@Composable
private fun SearchSkeleton(rows: Int) {
    ShimmerHost(Modifier.padding(horizontal = 4.dp)) { repeat(rows) { ListItemPlaceHolder() } }
}

@Composable
private fun SourceEmpty(margin: Dp) {
    Text(
        text = stringResource(R.string.no_results_found),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = margin, vertical = 12.dp),
    )
}

@Composable
private fun SourceFailed(source: SearchTab, margin: Dp, onRetry: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = margin, end = margin - 12.dp),
    ) {
        Text(
            text = stringResource(R.string.search_source_failed, stringResource(source.labelRes)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        SearchTextButton(stringResource(R.string.retry_button), onRetry)
    }
}

/** Ação de texto dos títulos. Neutra: o dourado fica para o que está escolhido ou tocando. */
@Composable
internal fun SearchTextButton(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) {
        Text(label)
    }
}

@Composable
private fun <T> ChipRow(
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (options.indexOf(selected) - 1).coerceAtLeast(0))
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(options) { option ->
            YumaChip(
                label = stringResource(label(option)),
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { this.selected = option == selected },
            )
        }
    }
}
