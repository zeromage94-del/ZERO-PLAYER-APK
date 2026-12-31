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
import androidx.compose.ui.unit.coerceAtLeast
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.WatchEndpoint
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.menu.YouTubePlaylistMenu
import re.muwmix.yuma.ui.menu.YouTubeSongMenu
import re.muwmix.yuma.ui.screens.collection.onCollectionDownloadClick
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherState
import re.muwmix.yuma.ui.screens.playlist.download.loadFullYoutubePlaylistSeeds
import re.muwmix.yuma.ui.screens.playlist.download.youtubePlaylistDownloadJobId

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
    searchState: OnlinePlaylistSearchState,
    mediaMetadataId: String?,
    playerConnection: PlayerConnection,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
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
        searchState.selection,
        mediaMetadataId,
    ) {
        OnlinePlaylistActions(
            onPlay = {
                val playEndpoint = playlist?.playEndpoint
                if (playEndpoint != null) {
                    playerConnection.playQueue(
                        YouTubeQueue.playlist(
                            playEndpoint,
                            fallbackItems = songs.map { it.toMediaItem() },
                            fallbackTitle = playlist.title,
                        ),
                    )
                } else if (playlist != null && songs.isNotEmpty()) {
                    // Os mixes do YouTube Music vêm sem o link de tocar: começa pela primeira música da lista.
                    playerConnection.playQueue(playlistQueueFrom(playlist, songs, startIndex = 0))
                }
            },
            onShuffle = {
                val shuffleEndpoint = playlist?.shuffleEndpoint
                val shuffled = songs.shuffled().map { it.toMediaItem() }
                if (shuffleEndpoint != null) {
                    playerConnection.playQueue(
                        YouTubeQueue.playlist(shuffleEndpoint, fallbackItems = shuffled, fallbackTitle = playlist.title),
                    )
                } else if (shuffled.isNotEmpty()) {
                    playerConnection.playQueue(ListQueue(title = playlist?.title, items = shuffled))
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
                        val startIndex = songs.indexOfFirst { it.id == song.item.second.id }.coerceAtLeast(0)
                        playerConnection.playQueue(playlistQueueFrom(currentPlaylist, songs, startIndex, song.item.second))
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
            onDownload = { shown ->
                onCollectionDownloadClick(
                    context = context,
                    shown = shown,
                    songIds = songs.map { it.id },
                    downloads = downloadUtil.downloads.value,
                    onConfirmRemove = onRequestRemoveDownloads,
                    onChooseFormat = {
                        openPlaylistDownload(
                            playlist = playlist,
                            loadedSongs = songs,
                            launcher = downloadLauncher,
                            scope = coroutineScope,
                            snackbarHostState = snackbarHostState,
                            loadFailedMessage = context.getString(R.string.download_load_playlist_failed),
                        )
                    },
                )
            },
            onRetry = onRetry,
            onLoadMore = onLoadMore,
            onArtistClick = { artistId ->
                navController.navigate("artist/$artistId")
            },
        )
    }

/** A playlist a partir de uma música dela. */
private fun playlistQueueFrom(
    playlist: PlaylistItem,
    songs: List<SongItem>,
    startIndex: Int,
    song: SongItem = songs[startIndex],
): YouTubeQueue =
    YouTubeQueue.playlist(
        endpoint =
            song.toPlaylistPlaybackEndpoint(
                playlistId = playlist.id,
                playlistPlayParams = playlist.playEndpoint?.params,
            ),
        preloadItem = song.toMediaMetadata(),
        // Fallback: if YouTube.next() fails, the songs already loaded here keep Next working.
        fallbackItems = songs.map { it.toMediaItem() },
        fallbackStartIndex = startIndex,
        fallbackTitle = playlist.title,
    )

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
    loadFailedMessage: String,
) {
    val current = playlist ?: return
    launcher.open(
        scope = scope,
        jobId = youtubePlaylistDownloadJobId(current.id),
        name = current.title,
        loadSeeds = { loadFullYoutubePlaylistSeeds(current.id, loadedSongs) },
        onLoadFailed = {
            scope.launch { snackbarHostState.showSnackbar(loadFailedMessage) }
        },
    )
}
