/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CONTENT_TYPE_ALBUM
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.GridThumbnailHeight
import re.muwmix.yuma.ui.component.LibraryAlbumGridItem
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.utils.backToMain

/** "Ver tudo" dos álbuns do artista que estão na Biblioteca. */
@Composable
fun ArtistAlbumsScreen(
    navController: NavController,
    viewModel: ArtistAlbumsViewModel = hiltViewModel(),
) {
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val artist by viewModel.artist.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    ArtistGrid(
        title = artist?.artist?.name.orEmpty(),
        detail = pluralStringResource(R.plurals.n_album, albums.size, albums.size),
        state = rememberLazyGridState(),
        navController = navController,
    ) {
        items(
            items = albums.distinctBy { it.id },
            key = { it.id },
            contentType = { CONTENT_TYPE_ALBUM },
        ) { album ->
            LibraryAlbumGridItem(
                navController = navController,
                menuState = menuState,
                coroutineScope = coroutineScope,
                album = album,
                isActive = album.id == mediaMetadata?.album?.id,
                isPlaying = isPlaying,
                modifier = Modifier.animateItem(),
            )
        }
    }
}

/** Grade com o nome sempre na barra: álbuns, vídeos e playlists não têm o que tocar de uma vez. */
@Composable
internal fun ArtistGrid(
    title: String,
    detail: String?,
    state: LazyGridState,
    navController: NavController,
    content: LazyGridScope.() -> Unit,
) {
    val insets = LocalPlayerAwareWindowInsets.current
    Column(Modifier.fillMaxSize()) {
        ZeroCollectionTopBar(
            title = title,
            scrollProgress = { 1f },
            onBack = { navController.navigateUp() },
            onBackToMain = { navController.backToMain() },
        )
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
            contentPadding =
                insets
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    .add(WindowInsets(left = GridMargin, right = GridMargin))
                    .asPaddingValues(),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (detail != null) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = CONTENT_TYPE_HEADER) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
            }
            content()
        }
    }
}

// Cada cartão já tem 4 dp de folga em volta: na tela a margem fica em 16 dp.
private val GridMargin = 12.dp
