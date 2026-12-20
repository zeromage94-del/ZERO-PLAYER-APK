/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu.selection

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.utils.SyncUtils
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import androidx.compose.ui.res.pluralStringResource

@Composable
internal fun SelectionSongMenuContent(
    songSelection: List<Song>,
    allInLibrary: Boolean,
    allLiked: Boolean,
    likeSourceHint: LikeSource?,
    downloadState: Int,
    songPosition: List<PlaylistSongMap>?,
    isFromCache: Boolean,
    downloads: Map<String, androidx.media3.exoplayer.offline.Download>,
    playerConnection: PlayerConnection,
    database: MusicDatabase,
    syncUtils: SyncUtils,
    coroutineScope: CoroutineScope,
    context: Context,
    onDismiss: () -> Unit,
    clearAction: () -> Unit,
    onShowChoosePlaylistDialog: () -> Unit,
    onShowRemoveDownloadDialog: () -> Unit,
    onRemoveFromCache: ((List<Song>) -> Unit)?,
) {
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = onDismiss)
    val selectionName = pluralStringResource(R.plurals.n_song, songSelection.size, songSelection.size)
    LazyColumn(
        userScrollEnabled = true,
        contentPadding =
            PaddingValues(
                start = 0.dp,
                top = 0.dp,
                end = 0.dp,
                bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding(),
            ),
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            SelectionMenuActionGrid(
                onPlay = {
                    onDismiss()
                    playerConnection.playQueue(
                        ListQueue(
                            title = context.getString(R.string.selection_title),
                            items = songSelection.map { it.toMediaItem() },
                        ),
                    )
                    clearAction()
                },
                onShuffle = {
                    onDismiss()
                    playerConnection.playQueue(
                        ListQueue(
                            title = context.getString(R.string.selection_title),
                            items = songSelection.shuffled().map { it.toMediaItem() },
                        ),
                    )
                    clearAction()
                },
                onAddToPlaylist = onShowChoosePlaylistDialog,
            )
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }

        item {
            SelectionSongPrimaryMenuItems(
                songSelection = songSelection,
                allInLibrary = allInLibrary,
                allLiked = allLiked,
                likeSourceHint = likeSourceHint,
                playerConnection = playerConnection,
                database = database,
                syncUtils = syncUtils,
                coroutineScope = coroutineScope,
                context = context,
                onDismiss = onDismiss,
                clearAction = clearAction,
            )
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }

        item {
            SelectionMenuDownloadSection(
                downloadState = downloadState,
                onShowRemoveDownloadDialog = onShowRemoveDownloadDialog,
                onDownload = {
                // Mesmo seletor das playlists (FLAC Qobuz, MP3 320 ou YouTube Music): antes a seleção
                // baixava direto o áudio do YouTube, sem perguntar o formato.
                    val snapshot = songSelection
                    downloadLauncher.open(
                        scope = coroutineScope,
                        jobId = "selection:${snapshot.map { it.id }.hashCode()}",
                        name = selectionName,
                        loadSeeds = { snapshot.map { song -> DownloadTrackSeed.of(song) } },
                    )
                },
            )
        }

        if (songPosition?.isNotEmpty() == true) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            item {
                MenuSurfaceSection {
                    SelectionSongPlaylistDeleteMenuItem(
                        positions = songPosition,
                        database = database,
                        coroutineScope = coroutineScope,
                        context = context,
                        onDismiss = onDismiss,
                        clearAction = clearAction,
                    )
                }
            }
        }

        if (isFromCache && onRemoveFromCache != null) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            item {
                MenuSurfaceSection {
                    NewMenuItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.remove_from_cache),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        leadingContent = {
                            Icon(
                                painter = painterResource(R.drawable.delete),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            onDismiss()
                            onRemoveFromCache(songSelection)
                            clearAction()
                        },
                        index = 0,
                        count = 1,
                    )
                }
            }
        }
    }
}
