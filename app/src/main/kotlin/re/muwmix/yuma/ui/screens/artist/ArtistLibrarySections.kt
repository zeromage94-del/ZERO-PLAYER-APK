/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CONTENT_TYPE_ALBUM
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.CONTENT_TYPE_LIST
import re.muwmix.yuma.constants.CONTENT_TYPE_SONG
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.screens.home.HomeLayoutConfig
import re.muwmix.yuma.ui.screens.home.HomeSectionHeader
import re.muwmix.yuma.ui.screens.home.LocalGridItem

private const val LIBRARY_SONGS_SHOWN = 5

/** O que existe do artista na Biblioteca: as primeiras músicas e os álbuns, cada um com "Ver tudo". */
internal fun LazyListScope.artistLibrarySections(
    artistId: String,
    uiState: ArtistUiState,
    cardWidth: Dp,
    navController: NavController,
    playerConnection: PlayerConnection,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    menuState: MenuState,
    haptics: YumaHaptics,
    coroutineScope: CoroutineScope,
) {
    val songs = uiState.librarySongs
    if (songs.isNotEmpty()) {
        item(key = "local_songs_header", contentType = CONTENT_TYPE_HEADER) {
            HomeSectionHeader(
                title = stringResource(R.string.songs),
                modifier = Modifier.padding(top = 8.dp),
                onClick = { navController.navigate("artist/$artistId/songs") },
            )
        }

        itemsIndexed(
            items = songs.take(LIBRARY_SONGS_SHOWN),
            key = { index, item -> "local_song_${item.id}_$index" },
            contentType = { _, _ -> CONTENT_TYPE_SONG },
        ) { index, song ->
            val unknownArtistLabel = stringResource(R.string.unknown_artist)
            val openMenu = {
                menuState.show {
                    SongMenu(
                        originalSong = song,
                        navController = navController,
                        onDismiss = menuState::dismiss,
                    )
                }
            }
            YumaTrackRow(
                song = song,
                onClick = {
                    if (song.id == mediaMetadata?.id) {
                        playerConnection.player.togglePlayPause()
                    } else {
                        playerConnection.playQueue(
                            ListQueue(
                                title = uiState.name ?: unknownArtistLabel,
                                items = songs.map { it.toMediaItem() },
                                startIndex = index,
                            ),
                        )
                    }
                },
                onLongClick = {
                    haptics.longPress()
                    openMenu()
                },
                onMenuClick = openMenu,
                showInLibraryIcon = true,
                isActive = song.id == mediaMetadata?.id,
                isPlaying = isPlaying,
                modifier = Modifier.fillMaxWidth().animateItem(),
            )
        }
    }

    val albums = uiState.libraryAlbums
    if (albums.isNotEmpty()) {
        item(key = "local_albums_header", contentType = CONTENT_TYPE_HEADER) {
            HomeSectionHeader(
                title = stringResource(R.string.albums),
                modifier = Modifier.padding(top = 8.dp),
                onClick = { navController.navigate("artist/$artistId/albums") },
            )
        }

        item(key = "local_albums", contentType = CONTENT_TYPE_LIST) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = HomeLayoutConfig.shelfHorizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(HomeLayoutConfig.shelfSpacing),
            ) {
                itemsIndexed(
                    items = albums,
                    key = { index, album -> "local_album_${album.id}_$index" },
                    contentType = { _, _ -> CONTENT_TYPE_ALBUM },
                ) { _, album ->
                    LocalGridItem(
                        item = album,
                        mediaMetadata = { mediaMetadata },
                        isPlaying = { isPlaying },
                        navController = navController,
                        playerConnection = playerConnection,
                        menuState = menuState,
                        scope = coroutineScope,
                        cardWidth = cardWidth,
                    )
                }
            }
        }
    }
}
