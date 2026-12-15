/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.menu.youtube.album

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.DownloadService
import moe.rukamori.archivetune.db.entities.AlbumWithSongs
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.download.DownloadTrackSeed
import moe.rukamori.archivetune.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog
import moe.rukamori.archivetune.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import moe.rukamori.archivetune.ui.screens.playlist.download.albumDownloadJobId
import moe.rukamori.archivetune.ui.screens.playlist.download.rememberPlaylistDownloadLauncher

@Composable
internal fun YouTubeAlbumMenuContent(
    albumItem: AlbumItem,
    album: AlbumWithSongs?,
    isInSpeedDial: Boolean,
    downloadState: Int,
    downloads: Map<String, androidx.media3.exoplayer.offline.Download>,
    playerConnection: PlayerConnection,
    context: Context,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleSpeedDial: () -> Unit,
    onViewArtist: () -> Unit,
) {
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    val launcherScope = rememberCoroutineScope()
    var pendingRemoveIds by remember { mutableStateOf<List<String>?>(null) }
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = onDismiss)
    pendingRemoveIds?.let { ids ->
        ConfirmRemoveCollectionDownloadsDialog(
            trackCount = ids.size,
            onConfirm = {
                pendingRemoveIds = null
                ids.forEach { id ->
                    DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, id, false)
                }
            },
            onDismiss = { pendingRemoveIds = null },
        )
    }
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
            YouTubeAlbumActionGrid(
                albumItem = albumItem,
                album = album,
                playerConnection = playerConnection,
                context = context,
                onDismiss = onDismiss,
            )
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }

        item {
            YouTubeAlbumPrimaryActions(
                album = album,
                isInSpeedDial = isInSpeedDial,
                playerConnection = playerConnection,
                onDismiss = onDismiss,
                onAddToPlaylist = onAddToPlaylist,
                onToggleSpeedDial = onToggleSpeedDial,
            )
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }

        item {
            YouTubeAlbumDownloadSection(
                downloadState = downloadState,
                onRemoveDownload = {
                    album?.songs?.map { it.id }?.takeIf { it.isNotEmpty() }?.let { pendingRemoveIds = it }
                },
                onDownload = {
                    // Mesmo seletor das playlists: FLAC Qobuz, MP3 320 Qobuz ou YouTube Music.
                    val cachedSongs = album?.songs.orEmpty()
                    downloadLauncher.open(
                        scope = launcherScope,
                        jobId = albumDownloadJobId(album?.album?.id ?: albumItem.id),
                        name = album?.album?.title ?: albumItem.title,
                        loadSeeds = {
                            if (cachedSongs.isNotEmpty()) {
                                cachedSongs.mapIndexed { index, song -> DownloadTrackSeed.of(song, trackNumber = index + 1) }
                            } else {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    moe.rukamori.archivetune.innertube.YouTube.album(albumItem.id)
                                        .getOrNull()
                                        ?.songs
                                        .orEmpty()
                                        .mapIndexed { index, songItem -> DownloadTrackSeed.of(songItem, trackNumber = index + 1) }
                                }
                            }
                        },
                    )
                },
            )
        }

        if (albumItem.artists != null) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            item {
                YouTubeAlbumArtistSection(
                    onViewArtist = onViewArtist,
                )
            }
        }
    }
}
