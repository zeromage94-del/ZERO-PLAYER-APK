/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu.youtube.playlist

import android.content.Context
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.utils.completed
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.utils.SyncUtils
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem

@Composable
internal fun YouTubePlaylistPrimaryMenuItems(
    playlist: PlaylistItem,
    songs: List<SongItem>,
    dbPlaylist: Playlist?,
    playerConnection: PlayerConnection,
    database: MusicDatabase,
    syncUtils: SyncUtils,
    coroutineScope: CoroutineScope,
    context: Context,
    snackbarHostState: SnackbarHostState?,
    onDismiss: () -> Unit,
    onShowChoosePlaylistDialog: () -> Unit,
    onShowImportPlaylistDialog: () -> Unit,
) {
    val actionCount = 5
    MenuSurfaceSection {
        NewMenuItem(
            headlineContent = { Text(text = stringResource(R.string.play_next)) },
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.playlist_play),
                    contentDescription = null,
                )
            },
            onClick = {
                coroutineScope.launch {
                    songs
                        .ifEmpty {
                            withContext(Dispatchers.IO) {
                                YouTube
                                    .playlist(playlist.id)
                                    .completed()
                                    .getOrNull()
                                    ?.songs
                                    .orEmpty()
                            }
                        }.let { list ->
                            playerConnection.playNext(list.map { it.toMediaItem() })
                        }
                }
                onDismiss()
            },
            index = 0,
            count = actionCount,
        )

        NewMenuItem(
            headlineContent = { Text(text = stringResource(R.string.add_to_queue)) },
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.queue_music),
                    contentDescription = null,
                )
            },
            onClick = {
                coroutineScope.launch {
                    songs
                        .ifEmpty {
                            withContext(Dispatchers.IO) {
                                YouTube
                                    .playlist(playlist.id)
                                    .completed()
                                    .getOrNull()
                                    ?.songs
                                    .orEmpty()
                            }
                        }.let { list ->
                            playerConnection.addToQueue(list.map { it.toMediaItem() })
                        }
                }
                onDismiss()
            },
            index = 1,
            count = actionCount,
        )

        NewMenuItem(
            headlineContent = { Text(text = stringResource(R.string.add_to_playlist)) },
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.playlist_add),
                    contentDescription = null,
                )
            },
            onClick = onShowChoosePlaylistDialog,
            index = 2,
            count = actionCount,
        )

        NewMenuItem(
            headlineContent = { Text(text = stringResource(R.string.import_playlist)) },
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.add),
                    contentDescription = null,
                )
            },
            onClick = onShowImportPlaylistDialog,
            index = 3,
            count = actionCount,
        )

        YouTubePlaylistSyncItem(
            playlist = playlist,
            dbPlaylist = dbPlaylist,
            database = database,
            syncUtils = syncUtils,
            coroutineScope = coroutineScope,
            context = context,
            snackbarHostState = snackbarHostState,
            index = 4,
            count = actionCount,
        )
    }
}
