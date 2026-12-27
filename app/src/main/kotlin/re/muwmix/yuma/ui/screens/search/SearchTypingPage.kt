/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.collect
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.SearchHistory
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.ui.component.DefaultDialog
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.screens.library.LibraryEntry
import re.muwmix.yuma.ui.screens.library.LibraryGrid
import re.muwmix.yuma.ui.screens.library.LibraryLayout
import re.muwmix.yuma.ui.screens.library.LibrarySectionTitle
import re.muwmix.yuma.ui.screens.library.rememberIsSpotifyActive
import re.muwmix.yuma.ui.screens.library.rememberLibraryActions
import re.muwmix.yuma.ui.screens.library.rememberLibraryNowPlaying
import re.muwmix.yuma.ui.screens.library.rememberSongListPlayer
import re.muwmix.yuma.ui.screens.library.wideItem
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.utils.SpotifyLinks

private const val LIBRARY_LIMIT = 3

/**
 * A página que abre com o teclado. Vazia mostra as buscas recentes; com texto, o que já é do usuário, sugestões e
 * resultados rápidos.
 */
@Composable
internal fun SearchTypingPage(
    query: String,
    navController: NavController,
    onFill: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchSuggestionsViewModel = hiltViewModel(),
    libraryViewModel: LibrarySearchViewModel = hiltViewModel(),
) {
    LaunchedEffect(query) {
        viewModel.updateQuery(query)
        libraryViewModel.search(query)
    }
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val hits by libraryViewModel.hits.collectAsStateWithLifecycle()
    val isSpotifyActive = rememberIsSpotifyActive()
    val library = remember(hits, isSpotifyActive) { hits.orEmpty().visibleHits(isSpotifyActive).preview(LIBRARY_LIMIT) }
    val nowPlaying = rememberLibraryNowPlaying()
    val actions = rememberSearchActions(navController, onPlayed = onClose)
    val libraryActions = rememberLibraryActions(navController)
    val playSongs = rememberSongListPlayer(remember(library) { library.songs() })
    var isClearDialogOpen by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val keyboard = LocalSoftwareKeyboardController.current
    val wasDragged = remember(query) { mutableStateOf(false) }
    LaunchedEffect(gridState, wasDragged) {
        gridState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                wasDragged.value = true
                // Rolar é ler a lista: o teclado sai da frente.
                keyboard?.hide()
            }
        }
    }
    // A biblioteca chega depois das sugestões e entra acima delas. Sem isto, ela nasceria fora da tela.
    DisposableEffect(query, library, suggestions) {
        if (!wasDragged.value) gridState.requestScrollToItem(0)
        onDispose {}
    }

    LibraryGrid(isGridView = false, state = gridState, modifier = modifier.imePadding()) { layout ->
        if (query.isBlank()) {
            recentSearches(suggestions.history, layout, onSearch, viewModel::deleteHistory) { isClearDialogOpen = true }
            return@LibraryGrid
        }

        val link = SpotifyLinks.find(query)
        if (link != null) {
            wideItem("search_link", layout) {
                val label =
                    when (link.kind) {
                        SpotifyLinks.Kind.PLAYLIST -> R.string.search_open_spotify_playlist
                        SpotifyLinks.Kind.ALBUM -> R.string.search_open_spotify_album
                    }
                SearchTextRow(stringResource(label), R.drawable.link, layout.margin, onClick = { onSearch(query) })
            }
            return@LibraryGrid
        }

        if (library.isNotEmpty()) {
            wideItem("search_library_title", layout) { LibrarySectionTitle(stringResource(R.string.search_in_library), layout.margin) }
            items(library, key = { "library:${it.key}" }, contentType = { "library" }) { hit ->
                LibraryHitRow(hit, layout, nowPlaying, libraryActions) { song ->
                    playSongs(library.songs().indexOf(song))
                    onClose()
                }
            }
        }
        if (suggestions.history.isNotEmpty() || suggestions.texts.isNotEmpty()) {
            wideItem("search_suggestions_title", layout) { LibrarySectionTitle(stringResource(R.string.suggestions), layout.margin) }
        }
        items(suggestions.history, key = { "recent:${it.query}" }, contentType = { "text" }) { entry ->
            SearchTextRow(entry.query, R.drawable.history, layout.margin, onClick = { onSearch(entry.query) }) {
                FillButton { onFill(entry.query) }
            }
        }
        items(suggestions.texts, key = { "suggestion:$it" }, contentType = { "text" }) { text ->
            SearchTextRow(text, R.drawable.ic_search, layout.margin, onClick = { onSearch(text) }) {
                FillButton { onFill(text) }
            }
        }
        if (suggestions.items.isNotEmpty()) {
            wideItem("search_youtube_title", layout) {
                LibrarySectionTitle(stringResource(R.string.home_provider_youtube_music), layout.margin)
            }
            items(suggestions.items, key = { "youtube:${it.id}" }, contentType = { "result" }) { item ->
                YouTubeResultRow(item, layout.margin, nowPlaying, actions)
            }
        }
    }

    if (isClearDialogOpen) {
        ClearHistoryDialog(
            onConfirm = {
                viewModel.clearHistory()
                isClearDialogOpen = false
            },
            onDismiss = { isClearDialogOpen = false },
        )
    }
}

private fun LazyGridScope.recentSearches(
    history: List<SearchHistory>,
    layout: LibraryLayout,
    onSearch: (String) -> Unit,
    onDelete: (SearchHistory) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) {
        wideItem("search_intro", layout) {
            ZeroStatePanel(
                title = stringResource(R.string.search_intro_title),
                iconRes = R.drawable.ic_search,
                message = stringResource(R.string.search_intro_detail),
            )
        }
        return
    }
    wideItem("search_recent_title", layout) {
        LibrarySectionTitle(stringResource(R.string.search_recent), layout.margin) {
            SearchTextButton(stringResource(R.string.clear), onClear)
        }
    }
    items(history, key = { "recent:${it.query}" }, contentType = { "text" }) { entry ->
        SearchTextRow(entry.query, R.drawable.history, layout.margin, onClick = { onSearch(entry.query) }) {
            IconButton(onClick = { onDelete(entry) }, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.close),
                    contentDescription = stringResource(R.string.remove_from_history),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Uma busca pronta: recente, sugerida ou um link reconhecido. */
@Composable
private fun SearchTextRow(
    text: String,
    @DrawableRes iconRes: Int,
    margin: Dp,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .yumaClickable(onClick = onClick)
                .padding(start = margin, end = margin - 12.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        trailing()
    }
}

/** Leva o texto para o campo, para continuar escrevendo a partir dele. */
@Composable
private fun FillButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            painter = painterResource(R.drawable.arrow_top_left),
            contentDescription = stringResource(R.string.search_fill),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ClearHistoryDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    DefaultDialog(
        onDismiss = onDismiss,
        content = {
            Text(
                text = stringResource(R.string.clear_search_history_confirm),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
        },
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.clear)) }
        },
    )
}

/** Sem o Spotify ligado, as playlists guardadas da conta não aparecem. */
internal fun List<LibraryHit>.visibleHits(isSpotifyActive: Boolean): List<LibraryHit> =
    if (isSpotifyActive) this else filterNot { it is LibraryHit.Entry && it.entry is LibraryEntry.AccountPlaylist }

internal fun List<LibraryHit>.songs(): List<Song> = mapNotNull { (it as? LibraryHit.Track)?.song }
