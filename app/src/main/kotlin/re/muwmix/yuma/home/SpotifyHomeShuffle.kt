/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.constants.UseSpotifyHomeKey
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.spotify.SpotifyLibraryRepository
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.ui.menu.SpotifyCollectionAction
import re.muwmix.yuma.ui.menu.loadSpotifyPlaylistTracks
import re.muwmix.yuma.ui.menu.runSpotifyCollectionAction
import re.muwmix.yuma.utils.rememberPreference

/**
 * Playlists do Spotify que o "Aleatório" da Home sorteia quando a Home é a do Spotify; `null` com a
 * Home do YouTube Music (aí valem os itens do [HomeViewModel]).
 */
@Composable
internal fun rememberSpotifyHomeShuffleSource(): List<SpotifyPlaylist>? {
    val useSpotifyHome by rememberPreference(UseSpotifyHomeKey, defaultValue = false)
    val spDc by rememberPreference(SpotifySpDcKey, defaultValue = "")
    val active = useSpotifyHome && spDc.isNotBlank()
    // Só o StateFlow do repositório: o ViewModel da biblioteca do Spotify sincroniza no init, e isto fica
    // na Scaffold, que existe desde a abertura do app.
    val context = LocalContext.current
    val repository =
        remember(context) {
            EntryPointAccessors
                .fromApplication(context.applicationContext, SpotifyLibraryRepositoryEntryPoint::class.java)
                .spotifyLibraryRepository()
        }
    val playlists by repository.playlists.collectAsStateWithLifecycle()
    LaunchedEffect(active) {
        // Lê o cache do disco (sem rede) se nenhuma tela do Spotify carregou as playlists ainda.
        if (active && repository.playlists.value.isEmpty()) repository.restoreCachedPlaylists()
    }
    return if (active) playlists.filter { it.id.isNotBlank() } else null
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface SpotifyLibraryRepositoryEntryPoint {
    fun spotifyLibraryRepository(): SpotifyLibraryRepository
}

/** Toca em ordem aleatória uma playlist sorteada da conta do Spotify, pela mesma fila das telas do Spotify. */
internal fun launchSpotifyHomeShuffle(
    coroutineScope: CoroutineScope,
    context: Context,
    playerConnection: PlayerConnection?,
    playlists: List<SpotifyPlaylist>,
) {
    val playlist = playlists.randomOrNull() ?: return
    runSpotifyCollectionAction(
        scope = coroutineScope,
        context = context,
        playerConnection = playerConnection,
        title = playlist.name,
        action = SpotifyCollectionAction.SHUFFLE,
        loadTracks = { loadSpotifyPlaylistTracks(playlist.id) },
        onDone = {},
    )
}
