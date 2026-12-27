/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.ArtistSongSortDescendingKey
import re.muwmix.yuma.constants.ArtistSongSortType
import re.muwmix.yuma.constants.ArtistSongSortTypeKey
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.CONTENT_TYPE_SONG
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.YumaSortHeader
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.library.ArtistSongsViewModel
import re.muwmix.yuma.ui.screens.playlist.auto.AutoPlaylistHeader
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.artistSongsDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/** "Ver tudo" das músicas do artista que estão na Biblioteca, com o mesmo cabeçalho das playlists. */
@Composable
fun ArtistSongsScreen(
    navController: NavController,
    viewModel: ArtistSongsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val coroutineScope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val (sortType, onSortTypeChange) = rememberEnumPreference(ArtistSongSortTypeKey, ArtistSongSortType.CREATE_DATE)
    val (sortDescending, onSortDescendingChange) = rememberPreference(ArtistSongSortDescendingKey, true)
    val artist by viewModel.artist.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    LaunchedEffect(Unit) { PlaylistDownloadCoordinator.ensureLoaded(context) }

    val name = artist?.artist?.name.orEmpty()
    val jobId = artistSongsDownloadJobId(viewModel.artistId)

    fun openMenu(song: Song) {
        menuState.show {
            SongMenu(originalSong = song, navController = navController, onDismiss = menuState::dismiss)
        }
    }

    ZeroCollectionScreen(
        title = name,
        cover = songs.firstOrNull()?.song?.thumbnailUrl,
        listState = lazyListState,
        isHeaderShown = true,
        itemsBeforeTracks = 2,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = name,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
            )
        },
    ) {
        item(key = "header", contentType = CONTENT_TYPE_HEADER) {
            AutoPlaylistHeader(
                title = name,
                songs = songs,
                iconRes = R.drawable.artist,
                jobId = jobId,
                onPlay = { playerConnection.playQueue(ListQueue(title = name, items = songs.map { it.toMediaItem() })) },
                onShuffle = {
                    playerConnection.playQueue(ListQueue(title = name, items = songs.shuffled().map { it.toMediaItem() }))
                },
                onDownload = {
                    downloadLauncher.open(
                        scope = coroutineScope,
                        jobId = jobId,
                        name = name,
                        loadSeeds = { songs.map { DownloadTrackSeed.of(it) } },
                    )
                },
                onResumeDownload = null,
            )
        }

        item(key = "sortHeader") {
            YumaSortHeader(
                sortType = sortType,
                sortDescending = sortDescending,
                onSortTypeChange = onSortTypeChange,
                onSortDescendingChange = onSortDescendingChange,
                sortTypeText = { option ->
                    when (option) {
                        ArtistSongSortType.CREATE_DATE -> R.string.sort_by_create_date
                        ArtistSongSortType.NAME -> R.string.sort_by_name
                        ArtistSongSortType.PLAY_TIME -> R.string.sort_by_play_time
                    }
                },
                modifier = Modifier.padding(start = 16.dp),
            )
        }

        itemsIndexed(
            items = songs,
            key = { index, item -> "${item.id}_$index" },
            contentType = { _, _ -> CONTENT_TYPE_SONG },
        ) { index, song ->
            YumaTrackRow(
                song = song,
                onClick = {
                    if (song.id == mediaMetadata?.id) {
                        playerConnection.player.togglePlayPause()
                    } else {
                        playerConnection.playQueue(
                            ListQueue(title = name, items = songs.map { it.toMediaItem() }, startIndex = index),
                        )
                    }
                },
                onLongClick = {
                    haptics.longPress()
                    openMenu(song)
                },
                onMenuClick = { openMenu(song) },
                showInLibraryIcon = true,
                isActive = song.id == mediaMetadata?.id,
                isPlaying = isPlaying,
                modifier = Modifier.fillMaxWidth().animateItem(),
            )
        }
    }

    PlaylistDownloadLauncherDialogs(downloadLauncher)
}
