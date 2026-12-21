/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.WatchEndpoint
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.menu.YouTubePlaylistMenu
import re.muwmix.yuma.ui.menu.YouTubeSongMenu
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherState
import re.muwmix.yuma.ui.screens.playlist.download.loadFullYoutubePlaylistSeeds
import re.muwmix.yuma.ui.screens.playlist.download.youtubePlaylistDownloadJobId
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.ui.utils.HeaderDownloadState
import re.muwmix.yuma.ui.utils.activeDownloadIds
import re.muwmix.yuma.ui.utils.sendRemoveDownloads

fun SongItem.toPlaylistPlaybackEndpoint(
    playlistId: String,
    playlistPlayParams: String?,
): WatchEndpoint {
    val baseEndpoint = endpoint ?: WatchEndpoint(videoId = id)
    return baseEndpoint.copy(
        videoId = baseEndpoint.videoId ?: id,
        playlistId = baseEndpoint.playlistId ?: playlistId,
        playlistSetVideoId = baseEndpoint.playlistSetVideoId ?: setVideoId,
        params = baseEndpoint.params ?: playlistPlayParams,
    )
}

fun toggleOnlinePlaylistLike(
    database: MusicDatabase,
    playlist: PlaylistItem?,
    dbPlaylist: Playlist?,
    songs: List<SongItem>,
) {
    val current = playlist ?: return
    if (dbPlaylist?.playlist == null) {
        database.transaction {
            val existingPlaylist = playlistEntityByBrowseId(current.id)
            val targetPlaylistId =
                if (existingPlaylist == null) {
                    val playlistEntity =
                        PlaylistEntity(
                            name = current.title,
                            browseId = current.id,
                            thumbnailUrl = current.thumbnail,
                            isEditable = current.isEditable,
                            playEndpointParams = current.playEndpoint?.params,
                            shuffleEndpointParams = current.shuffleEndpoint?.params,
                            radioEndpointParams = current.radioEndpoint?.params,
                        ).toggleLike()
                    insert(playlistEntity)
                    playlistEntityByBrowseId(current.id)?.id ?: playlistEntity.id
                } else {
                    val refreshedPlaylist =
                        existingPlaylist.copy(
                            name = current.title,
                            browseId = current.id,
                            thumbnailUrl = current.thumbnail,
                            isEditable = current.isEditable,
                            playEndpointParams = current.playEndpoint?.params,
                            shuffleEndpointParams = current.shuffleEndpoint?.params,
                            radioEndpointParams = current.radioEndpoint?.params,
                        )
                    update(
                        if (existingPlaylist.bookmarkedAt == null) {
                            refreshedPlaylist.toggleLike()
                        } else {
                            refreshedPlaylist
                        },
                    )
                    existingPlaylist.id
                }
            if (songs.isNotEmpty()) {
                clearPlaylist(targetPlaylistId)
                songs
                    .onEach { song -> insert(song.toMediaMetadata()) }
                    .mapIndexed { index, song ->
                        PlaylistSongMap(
                            songId = song.id,
                            playlistId = targetPlaylistId,
                            position = index,
                            setVideoId = song.setVideoId,
                        )
                    }.forEach(::insert)
            }
        }
    } else {
        database.transaction {
            val currentPlaylist = dbPlaylist.playlist
            update(currentPlaylist, current)
            update(currentPlaylist.toggleLike())
        }
    }
}

@Composable
fun rememberOnlinePlaylistActions(
    playlist: PlaylistItem?,
    songs: List<SongItem>,
    dbPlaylist: Playlist?,
    downloadUiState: OnlinePlaylistDownloadUiState,
    searchState: OnlinePlaylistSearchState,
    mediaMetadataId: String?,
    playerConnection: PlayerConnection,
    database: MusicDatabase,
    coroutineScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    navController: NavController,
    menuState: MenuState,
    context: Context,
    haptics: YumaHaptics,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    downloadLauncher: PlaylistDownloadLauncherState,
    onRequestRemoveDownloads: (List<String>) -> Unit,
): OnlinePlaylistActions =
    remember(
        playlist,
        songs,
        dbPlaylist,
        downloadUiState.downloadState,
        downloadUiState.downloads,
        searchState.selection,
        mediaMetadataId,
    ) {
        OnlinePlaylistActions(
            onPlay = {
                playlist?.playEndpoint?.let { playEndpoint ->
                    playerConnection.playQueue(
                        YouTubeQueue.playlist(playEndpoint),
                    )
                }
            },
            onShuffle = {
                playlist?.shuffleEndpoint?.let { shuffleEndpoint ->
                    playerConnection.playQueue(
                        YouTubeQueue.playlist(shuffleEndpoint),
                    )
                }
            },
            onRadio = {
                playlist?.radioEndpoint?.let { radioEndpoint ->
                    playerConnection.playQueue(
                        YouTubeQueue(radioEndpoint),
                    )
                }
            },
            onMix = {
                val currentPlaylist = playlist ?: return@OnlinePlaylistActions
                val mixEndpoint = currentPlaylist.shuffleEndpoint ?: currentPlaylist.radioEndpoint
                if (mixEndpoint != null) {
                    playerConnection.playQueue(
                        if (mixEndpoint == currentPlaylist.shuffleEndpoint) {
                            YouTubeQueue.playlist(mixEndpoint)
                        } else {
                            YouTubeQueue(mixEndpoint)
                        },
                    )
                }
            },
            onSongClick = { song ->
                if (!searchState.selection) {
                    if (song.item.second.id == mediaMetadataId) {
                        playerConnection.player.togglePlayPause()
                    } else {
                        val currentPlaylist = playlist ?: return@OnlinePlaylistActions
                        // Fallback: if YouTube.next() fails, the songs already loaded here keep Next working.
                        val loaded = songs
                        playerConnection.playQueue(
                            YouTubeQueue.playlist(
                                endpoint =
                                    song.item.second
                                        .toPlaylistPlaybackEndpoint(
                                            playlistId = currentPlaylist.id,
                                            playlistPlayParams =
                                                currentPlaylist.playEndpoint
                                                    ?.params,
                                        ),
                                preloadItem = song.item.second.toMediaMetadata(),
                                fallbackItems = loaded.map { it.toMediaItem() },
                                fallbackStartIndex = loaded.indexOfFirst { it.id == song.item.second.id }.coerceAtLeast(0),
                                fallbackTitle = currentPlaylist.title,
                            ),
                        )
                    }
                } else {
                    song.isSelected = !song.isSelected
                }
            },
            onSongLongClick = { song ->
                haptics.longPress()
                if (!searchState.selection) {
                    searchState.selection = true
                }
                searchState.wrappedSongs.forEach { it.isSelected = false }
                song.isSelected = true
            },
            onLike = {
                toggleOnlinePlaylistLike(
                    database = database,
                    playlist = playlist,
                    dbPlaylist = dbPlaylist,
                    songs = songs,
                )
            },
            onMenu = {
                val current = playlist ?: return@OnlinePlaylistActions
                menuState.show {
                    YouTubePlaylistMenu(
                        playlist = current,
                        songs = songs,
                        coroutineScope = coroutineScope,
                        onDismiss = menuState::dismiss,
                        selectAction = { searchState.selection = true },
                        canSelect = true,
                        snackbarHostState = snackbarHostState,
                    )
                }
            },
            onSongMenu = { songItem ->
                menuState.show {
                    YouTubeSongMenu(
                        song = songItem,
                        navController = navController,
                        onDismiss = menuState::dismiss,
                    )
                }
            },
            onSongToggleLike = { songItem ->
                coroutineScope.launch(Dispatchers.IO) {
                    val currentSong = database.getSongById(songItem.id)
                        ?: run {
                            database.insert(songItem.toMediaMetadata())
                            database.getSongById(songItem.id)
                        }
                    currentSong?.let {
                        val updated = it.song.localToggleLike(LikeSource.YTM)
                        database.update(updated)
                        playerConnection.service.syncUtils.likeSong(updated, LikeSource.YTM)
                    }
                }
            },
            onDownload = {
                val songIds = songs.map { it.id }
                when (downloadUiState.downloadState) {
                    HeaderDownloadState.Completed -> {
                        // Apagar a playlist inteira só depois de confirmar.
                        onRequestRemoveDownloads(songIds)
                    }

                    is HeaderDownloadState.Partial -> {
                        val activeIds = activeDownloadIds(songIds, downloadUiState.downloads)
                        if (activeIds.isNotEmpty()) {
                            sendRemoveDownloads(
                                context = context,
                                songIds = activeIds,
                            )
                            downloadUiState.downloadsPaused = false
                            downloadUiState.dismissed = true
                        } else {
                            openPlaylistDownload(playlist, songs, downloadLauncher, coroutineScope, snackbarHostState)
                        }
                    }

                    HeaderDownloadState.None -> {
                        openPlaylistDownload(playlist, songs, downloadLauncher, coroutineScope, snackbarHostState)
                    }
                }
            },
            onRetry = onRetry,
            onLoadMore = onLoadMore,
            onArtistClick = { artistId ->
                navController.navigate("artist/$artistId")
            },
        )
    }

/**
 * "Baixar playlist" do YouTube Music: carrega a playlist inteira e abre o mesmo seletor das playlists
 * do Spotify (FLAC Qobuz, MP3 320 Qobuz ou YouTube Music Opus/AAC).
 */
internal fun openPlaylistDownload(
    playlist: PlaylistItem?,
    loadedSongs: List<SongItem>,
    launcher: PlaylistDownloadLauncherState,
    scope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
) {
    val current = playlist ?: return
    launcher.open(
        scope = scope,
        jobId = youtubePlaylistDownloadJobId(current.id),
        name = current.title,
        loadSeeds = { loadFullYoutubePlaylistSeeds(current.id, loadedSongs) },
        onLoadFailed = {
            scope.launch { snackbarHostState.showSnackbar("Não foi possível carregar a playlist") }
        },
    )
}
