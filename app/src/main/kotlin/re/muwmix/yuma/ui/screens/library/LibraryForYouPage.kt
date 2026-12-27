/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.library.SmartPlaylistPreset
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.navigation.SettingsRoutes

/** Página "Para você": o que o app monta sozinho, fora do caminho da coleção. */
@Composable
internal fun LibraryForYouPage(
    navController: NavController,
    scrollSignal: Int,
    viewModel: LibraryMixViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val connection = LocalPlayerConnection.current
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollSignal, gridState)

    val topMixes by viewModel.topMixesUiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.ensureInitialTopMixes()
        viewModel.topMixEvents.collect { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    LibraryGrid(isGridView = false, state = gridState) { layout ->
        wideItem("top_mixes", layout) {
            TopMixesForYouSection(
                state = topMixes,
                onRefresh = viewModel::refreshTopMixes,
                onConfigureAi = { navController.navigate(SettingsRoutes.AI_INTEGRATION) },
                onPlayMix = { mix ->
                    if (mix.tracks.isNotEmpty()) {
                        connection?.playQueue(ListQueue(title = mix.title, items = mix.tracks.map { it.toMediaItem() }))
                    }
                },
            )
        }
        wideItem("create_title", layout) {
            LibrarySectionTitle(stringResource(R.string.library_create_and_discover), layout.margin, Modifier.padding(top = 16.dp))
        }
        item(key = "ai_playlist") {
            AiPlaylistRow(
                margin = layout.margin,
                onConfigureAi = { navController.navigate(SettingsRoutes.AI_INTEGRATION) },
                onOpenPlaylist = { playlistId -> navController.navigate("local_playlist/$playlistId") },
            )
        }
        item(key = "discover_unheard") {
            DiscoverUnheardRow(
                margin = layout.margin,
                onPlay = { title, songs ->
                    connection?.playQueue(ListQueue(title = title, items = songs.map { it.toMediaItem() }))
                },
            )
        }
        wideItem("smart_title", layout) {
            LibrarySectionTitle(stringResource(R.string.smart_playlists), layout.margin, Modifier.padding(top = 16.dp))
        }
        items(SmartPlaylistPreset.entries, key = { it.id }, contentType = { "smart_playlist" }) { preset ->
            LibraryRow(
                title = stringResource(preset.titleRes),
                subtitle = stringResource(preset.subtitleRes),
                margin = layout.margin,
                onClick = { navController.navigate("smart_playlist/${preset.id}") },
                iconRes = R.drawable.playlist_play,
            )
        }
        item(key = "cached") {
            LibraryRow(
                title = stringResource(R.string.cached),
                subtitle = stringResource(R.string.instant_playback),
                margin = layout.margin,
                onClick = { navController.navigate("cache_playlist/cached") },
                iconRes = R.drawable.cached,
                transformKey = "playlist-cached",
            )
        }
    }
}
