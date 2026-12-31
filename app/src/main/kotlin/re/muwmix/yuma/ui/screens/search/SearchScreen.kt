/*
 * ArchiveTune (2026)
 * Â© Rukamori â€” github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package re.muwmix.yuma.ui.screens.search

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.pages.MoodAndGenres
import re.muwmix.yuma.search.SearchDiscoveryUiModel
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.component.shimmer.TextPlaceholder
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.navigation.buildYouTubeBrowseRoute
import re.muwmix.yuma.ui.scaffold.BindHeaderScroll
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.screens.home.HomeLayoutConfig
import re.muwmix.yuma.ui.screens.home.HomeSectionHeader
import re.muwmix.yuma.ui.screens.home.YouTubeGridItemWrapper
import re.muwmix.yuma.ui.screens.library.LibraryNowPlaying
import re.muwmix.yuma.ui.screens.library.rememberLibraryNowPlaying
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.theme.zeroShape

/** Quantos humores e gêneros aparecem antes de "Ver tudo". */
private const val MOOD_LIMIT = 8
private const val SONG_LIMIT = 6

/** Aba Buscar: o campo no topo e, embaixo, o que explorar sem digitar nada. */
@Composable
internal fun SearchScreen(
    navController: NavController,
    onSearchClick: () -> Unit,
    headerScrollConnection: NestedScrollConnection? = null,
    viewModel: SearchDiscoveryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()

    BindHeaderScroll(
        connection = headerScrollConnection,
        lazyListState = lazyListState,
        hasCollapsibleHeader = false,
        standardThreshold = 48.dp,
    )

    val backStackEntry = LocalLifecycleOwner.current as? NavBackStackEntry
    LaunchedEffect(backStackEntry) {
        val savedStateHandle = backStackEntry?.savedStateHandle ?: return@LaunchedEffect
        savedStateHandle.getStateFlow("scrollToTop", false).collect { shouldScroll ->
            if (shouldScroll) {
                lazyListState.animateScrollToItem(0)
                savedStateHandle["scrollToTop"] = false
            }
        }
    }

    val nowPlaying = rememberLibraryNowPlaying()
    val searchActions = rememberSearchActions(navController)

    LazyColumn(
        state = lazyListState,
        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
        modifier =
            Modifier
                .fillMaxSize()
                // A rolagem daqui só mexe no cabeçalho desta aba.
                .then(if (headerScrollConnection != null) Modifier.nestedScroll(headerScrollConnection) else Modifier),
    ) {
        item(key = "search_field", contentType = "search_field") {
            SearchFieldButton(
                text = "",
                onClick = onSearchClick,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            )
        }

        when (val current = state) {
            SearchDiscoveryScreenState.Loading ->
                item(key = "search_loading", contentType = "search_loading") { DiscoveryLoading() }

            SearchDiscoveryScreenState.Empty ->
                item(key = "search_empty", contentType = "search_empty") {
                    DiscoveryFailed(stringResource(R.string.no_results_found), viewModel::retry)
                }

            is SearchDiscoveryScreenState.Error ->
                item(key = "search_error", contentType = "search_error") {
                    DiscoveryFailed(stringResource(current.messageResId), viewModel::retry)
                }

            is SearchDiscoveryScreenState.Success -> discovery(current.data, navController, nowPlaying, searchActions)
        }
    }
}

private fun LazyListScope.discovery(
    data: SearchDiscoveryUiModel,
    navController: NavController,
    nowPlaying: LibraryNowPlaying,
    searchActions: SearchActions,
) {
    if (data.moodAndGenres.isNotEmpty()) {
        item(key = "moods_title", contentType = "section_title") {
            HomeSectionHeader(
                title = stringResource(R.string.mood_and_genres),
                onClick = { navController.navigate(Screens.MoodAndGenres.route) },
            )
        }
        item(key = "moods", contentType = "moods") { MoodTiles(data.moodAndGenres.take(MOOD_LIMIT), navController) }
    }
    if (data.suggestedSongs.isNotEmpty()) {
        item(key = "songs_title", contentType = "section_title") {
            HomeSectionHeader(stringResource(R.string.search_suggested_songs), Modifier.padding(top = 16.dp))
        }
        items(data.suggestedSongs.take(SONG_LIMIT), key = { "song:${it.id}" }, contentType = { "song" }) { song ->
            YouTubeResultRow(song, 16.dp, nowPlaying, searchActions)
        }
    }
    shelf("artists", R.string.search_suggested_artists, data.suggestedArtists, navController)
    shelf("albums", R.string.search_trending_albums, data.trendingAlbums, navController)
}

private fun LazyListScope.shelf(
    key: String,
    @StringRes titleRes: Int,
    items: List<YTItem>,
    navController: NavController,
) {
    if (items.isEmpty()) return
    item(key = "${key}_title", contentType = "section_title") {
        HomeSectionHeader(stringResource(titleRes), Modifier.padding(top = 16.dp))
    }
    item(key = key, contentType = "shelf") { DiscoveryShelf(items, navController) }
}

/** Fileira de capas, com o mesmo cartão do Início. */
@Composable
private fun DiscoveryShelf(items: List<YTItem>, navController: NavController) {
    val connection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val scope = rememberCoroutineScope()
    val metadata by connection.mediaMetadata.collectAsStateWithLifecycle()
    val isPlaying by connection.isPlaying.collectAsStateWithLifecycle()
    BoxWithConstraints {
        val cardWidth = HomeLayoutConfig.cardWidth(maxWidth)
        val artistSize = HomeLayoutConfig.artistSize(maxWidth)
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeLayoutConfig.shelfHorizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(HomeLayoutConfig.shelfSpacing),
        ) {
            items(items, key = { it.id }, contentType = { "card" }) { item ->
                YouTubeGridItemWrapper(
                    item = item,
                    mediaMetadata = { metadata },
                    isPlaying = { isPlaying },
                    navController = navController,
                    playerConnection = connection,
                    menuState = menuState,
                    scope = scope,
                    cardWidth = cardWidth,
                    artistSize = artistSize,
                )
            }
        }
    }
}

/** Humores e gêneros em cartões grafite; a cor de cada um fica só na faixa lateral. */
@Composable
private fun MoodTiles(moods: List<MoodAndGenres.Item>, navController: NavController) {
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        val isLargeFont = LocalDensity.current.fontScale > 1.3f
        val columns =
            when {
                maxWidth >= 600.dp -> if (isLargeFont) 2 else 4
                isLargeFont -> 1
                else -> 2
            }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            moods.chunked(columns).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    line.forEach { mood ->
                        MoodTile(mood, Modifier.weight(1f)) {
                            navController.navigate(buildYouTubeBrowseRoute(mood.endpoint.browseId, mood.endpoint.params))
                        }
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun MoodTile(mood: MoodAndGenres.Item, modifier: Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxHeight()
                .heightIn(min = 56.dp)
                .yumaClickable(onClick = onClick)
                .clip(zeroShape(ZeroRadius.Medium))
                .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Box(
            Modifier
                .padding(start = 12.dp)
                .size(width = 3.dp, height = 20.dp)
                .background(Color(mood.stripeColor).copy(alpha = 1f), CircleShape),
        )
        Text(
            text = mood.title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun DiscoveryLoading() {
    ShimmerHost(Modifier.fillMaxWidth()) {
        TextPlaceholder(height = 24.dp, modifier = Modifier.padding(horizontal = 16.dp))
        repeat(4) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                repeat(2) {
                    Spacer(
                        Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(zeroShape(ZeroRadius.Medium))
                            .background(MaterialTheme.colorScheme.onSurface),
                    )
                }
            }
        }
        repeat(3) { ListItemPlaceHolder(Modifier.padding(horizontal = 4.dp)) }
    }
}

@Composable
private fun DiscoveryFailed(message: String, onRetry: () -> Unit) {
    ZeroStatePanel(
        title = message,
        iconRes = R.drawable.error,
        message = stringResource(R.string.search_discovery_failed),
        kind = ZeroStateKind.Error,
        action = ZeroStateAction(stringResource(R.string.retry_button), onClick = onRetry),
    )
}
