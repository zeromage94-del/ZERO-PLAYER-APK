/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu

import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewAction
import re.muwmix.yuma.ui.component.NewActionGrid
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.main.LocalSyncUtils
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.utils.isTrackLiked

/**
 * Menu da seleção múltipla de faixas do Spotify: as mesmas ações da seleção das músicas do YouTube Music,
 * mas com as faixas do Spotify (o menu genérico baixaria os IDs `spotify:` pelo caminho do YouTube).
 */
@Composable
fun SpotifyTracksSelectionMenu(
    tracks: List<SpotifyTrack>,
    likedKeys: Set<String>,
    onDismiss: () -> Unit,
    clearAction: () -> Unit,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val syncUtils = playerConnection?.service?.syncUtils ?: LocalSyncUtils.current
    val scope = rememberCoroutineScope()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = {
        onDismiss()
        clearAction()
    })
    val title = stringResource(R.string.selection_title)
    var showAddToPlaylist by remember { mutableStateOf(false) }
    val allLiked = remember(tracks, likedKeys) { tracks.all { likedKeys.isTrackLiked(it) } }

    AddToPlaylistDialog(
        isVisible = showAddToPlaylist,
        onGetSong = {
            val metadata = tracks.mapNotNull { it.toPlaceholderMetadata() }
            database.withTransaction { metadata.forEach { insert(it) } }
            metadata.map { it.id }
        },
        onDismiss = { showAddToPlaylist = false },
        onAddComplete = { _, playlistNames ->
            val message =
                if (playlistNames.size == 1) {
                    resources.getString(R.string.added_to_playlist, playlistNames.first())
                } else {
                    resources.getString(R.string.added_to_n_playlists, playlistNames.size)
                }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            onDismiss()
            clearAction()
        },
    )

    fun run(action: SpotifyCollectionAction) =
        runSpotifyCollectionAction(scope, context, playerConnection, title, action, { tracks }) {
            onDismiss()
            clearAction()
        }

    Text(
        text = pluralStringResource(R.plurals.n_selected, tracks.size, tracks.size),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.height(32.dp),
    )

    LazyColumn(
        contentPadding =
            PaddingValues(bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()),
    ) {
        item { Spacer(modifier = Modifier.height(8.dp)) }
        item {
            NewActionGrid(
                actions =
                    buildList {
                        if (playerConnection != null) {
                            add(selectionAction(R.drawable.play, stringResource(R.string.play)) { run(SpotifyCollectionAction.PLAY) })
                            add(selectionAction(R.drawable.shuffle, stringResource(R.string.shuffle)) { run(SpotifyCollectionAction.SHUFFLE) })
                            add(selectionAction(R.drawable.playlist_play, stringResource(R.string.play_next)) { run(SpotifyCollectionAction.PLAY_NEXT) })
                            add(selectionAction(R.drawable.queue_music, stringResource(R.string.add_to_queue)) { run(SpotifyCollectionAction.ADD_TO_QUEUE) })
                        }
                        add(selectionAction(R.drawable.playlist_add, stringResource(R.string.add_to_playlist)) { showAddToPlaylist = true })
                        add(
                            selectionAction(R.drawable.download, stringResource(R.string.action_download)) {
                                val snapshot = tracks
                                downloadLauncher.open(
                                    scope = scope,
                                    jobId = "spotify_selection:${snapshot.map { it.id }.hashCode()}",
                                    name = title,
                                    loadSeeds = { snapshot.distinctBy { it.id }.map(DownloadTrackSeed::of) },
                                )
                            },
                        )
                        add(selectionAction(R.drawable.share, stringResource(R.string.export_m3u8)) { run(SpotifyCollectionAction.EXPORT_M3U8) })
                    },
            )
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
        item {
            MenuSurfaceSection {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(if (allLiked) R.string.dislike_all else R.string.like_all)) },
                    leadingContent = {
                        Icon(
                            painter = painterResource(if (allLiked) R.drawable.favorite else R.drawable.favorite_border),
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        val snapshot = tracks
                        val likeAll = !allLiked
                        scope.launch(Dispatchers.IO) {
                            // Só mexe nas que precisam: curtir tudo não descurte as já curtidas (e vice-versa).
                            snapshot
                                .filter { likedKeys.isTrackLiked(it) != likeAll }
                                .forEach { SpotifyLibraryMutations.toggleTrackLike(it, database, syncUtils) }
                        }
                        onDismiss()
                        clearAction()
                    },
                    index = 0,
                    count = 1,
                )
            }
        }
    }
}

private fun selectionAction(iconRes: Int, label: String, onClick: () -> Unit) =
    NewAction(
        icon = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        text = label,
        onClick = onClick,
    )
