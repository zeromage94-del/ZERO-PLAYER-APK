/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.AlbumWithSongs
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.LocalAlbumRadio
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.menu.AlbumMenu
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherState
import re.muwmix.yuma.ui.screens.playlist.download.albumDownloadJobId

@Composable
fun rememberAlbumActions(
    albumWithSongs: AlbumWithSongs?,
    playerConnection: PlayerConnection,
    database: MusicDatabase,
    menuState: MenuState,
    navController: NavController,
    context: Context,
    downloadLauncher: PlaylistDownloadLauncherState,
    coroutineScope: CoroutineScope,
    onRequestRemoveDownloads: (List<String>) -> Unit,
): AlbumActions {
    return remember(
        albumWithSongs,
        context,
        playerConnection,
        database,
        menuState,
        navController,
    ) {
        val currentAlbumWithSongs = albumWithSongs
        if (currentAlbumWithSongs != null) {
            AlbumActions(
                onPlay = {
                    val mediaId = currentAlbumWithSongs.songs.firstOrNull()?.id
                    if (re.muwmix.yuma.BuildConfig.DEBUG) {
                        val attemptId = re.muwmix.yuma.playback.PlaybackTiming.markClick(mediaId)
                        re.muwmix.yuma.playback.PlaybackTiming.log(
                            "TRACK_CLICKED", attemptId = attemptId, mediaId = mediaId, extra = "src=albumPlay",
                        )
                    }
                    playerConnection.playQueue(
                        LocalAlbumRadio(currentAlbumWithSongs),
                    )
                },
                onShuffle = {
                    val shuffled = currentAlbumWithSongs.songs.shuffled()
                    val mediaId = shuffled.firstOrNull()?.id
                    if (re.muwmix.yuma.BuildConfig.DEBUG) {
                        val attemptId = re.muwmix.yuma.playback.PlaybackTiming.markClick(mediaId)
                        re.muwmix.yuma.playback.PlaybackTiming.log(
                            "TRACK_CLICKED", attemptId = attemptId, mediaId = mediaId, extra = "src=albumShuffle",
                        )
                    }
                    playerConnection.playQueue(
                        LocalAlbumRadio(currentAlbumWithSongs.copy(songs = shuffled)),
                    )
                },
                onSongClick = { index ->
                    val mediaId = currentAlbumWithSongs.songs.getOrNull(index)?.id
                    if (re.muwmix.yuma.BuildConfig.DEBUG) {
                        val attemptId = re.muwmix.yuma.playback.PlaybackTiming.markClick(mediaId)
                        re.muwmix.yuma.playback.PlaybackTiming.log(
                            "TRACK_CLICKED", attemptId = attemptId, mediaId = mediaId, extra = "src=albumSong index=$index",
                        )
                    }
                    playerConnection.playQueue(
                        LocalAlbumRadio(currentAlbumWithSongs, startIndex = index),
                    )
                },
                onLike = {
                    database.query {
                        update(currentAlbumWithSongs.album.toggleLike())
                    }
                },
                onMenu = {
                    menuState.show {
                        AlbumMenu(
                            originalAlbum =
                                Album(
                                    currentAlbumWithSongs.album,
                                    currentAlbumWithSongs.artists,
                                ),
                            navController = navController,
                            onDismiss = menuState::dismiss,
                        )
                    }
                },
                onDownload = { shown ->
                    when {
                        shown is CollectionDownload.Done && shown.isRemovable -> {
                            // Apagar o álbum inteiro só depois de confirmar.
                            onRequestRemoveDownloads(currentAlbumWithSongs.songs.map { it.id })
                        }

                        else -> {
                            // Mesmo seletor das playlists: FLAC Qobuz, MP3 320 Qobuz ou YouTube Music.
                            val songs = currentAlbumWithSongs.songs
                            downloadLauncher.open(
                                scope = coroutineScope,
                                jobId = albumDownloadJobId(currentAlbumWithSongs.album.id),
                                name = currentAlbumWithSongs.album.title,
                                loadSeeds = { songs.mapIndexed { index, song -> DownloadTrackSeed.of(song, trackNumber = index + 1) } },
                            )
                        }
                    }
                },
            )
        } else {
            AlbumActions()
        }
    }
}
