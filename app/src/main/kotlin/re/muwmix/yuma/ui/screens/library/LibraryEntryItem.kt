/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.EnableSpotifyKey
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.models.PlaylistSource
import re.muwmix.yuma.models.playlistSource
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyAccountViewModel
import re.muwmix.yuma.spotify.SpotifyLikedSongsQueue
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.AlbumMenu
import re.muwmix.yuma.ui.menu.ArtistMenu
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.menu.SpotifyPlaylistMenu
import re.muwmix.yuma.ui.navigation.SPOTIFY_LIKED_TRANSFORM_KEY
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.utils.rememberPreference

/** O que toca agora, para marcar em dourado a linha de onde a música veio. */
@Immutable
internal data class LibraryNowPlaying(
    val songId: String? = null,
    val albumId: String? = null,
    val queueTitle: String? = null,
    val isPlaying: Boolean = false,
)

@Composable
internal fun rememberLibraryNowPlaying(): LibraryNowPlaying {
    val connection = LocalPlayerConnection.current ?: return LibraryNowPlaying()
    val metadata by connection.mediaMetadata.collectAsStateWithLifecycle()
    val queueTitle by connection.queueTitle.collectAsStateWithLifecycle()
    val isPlaying by connection.isPlaying.collectAsStateWithLifecycle()
    return LibraryNowPlaying(
        songId = metadata?.id,
        albumId = metadata?.album?.id,
        queueTitle = queueTitle,
        isPlaying = isPlaying,
    )
}

/** Conta do Spotify ligada nas Configurações e conectada. */
@Composable
internal fun rememberIsSpotifyActive(accountViewModel: SpotifyAccountViewModel = hiltViewModel()): Boolean {
    val (isEnabled) = rememberPreference(EnableSpotifyKey, true)
    val spDc by rememberPreference(SpotifySpDcKey, defaultValue = "")
    val account by accountViewModel.uiState.collectAsStateWithLifecycle()
    return isEnabled && (account.isAuthenticated || spDc.isNotBlank())
}

/** Abrir e mostrar o menu de cada tipo de item, igual em todas as páginas da Biblioteca. */
@Stable
internal class LibraryActions(
    private val navController: NavController,
    private val menuState: MenuState,
    private val haptics: YumaHaptics,
    private val scope: CoroutineScope,
) {
    fun open(entry: LibraryEntry) {
        when (entry) {
            is LibraryEntry.AppPlaylist -> openPlaylist(navController, entry.playlist)
            is LibraryEntry.AccountPlaylist -> navController.navigate("spotify_playlist/${entry.playlist.id}")
            is LibraryEntry.SavedAlbum -> navController.navigate("album/${entry.album.id}")
            is LibraryEntry.FollowedArtist -> navController.navigate("artist/${entry.artist.id}")
        }
    }

    fun showMenu(entry: LibraryEntry) {
        haptics.longPress()
        menuState.show {
            when (entry) {
                is LibraryEntry.AppPlaylist -> triggerPlaylistMenu(entry.playlist, scope, menuState)
                is LibraryEntry.AccountPlaylist ->
                    SpotifyPlaylistMenu(
                        playlist = entry.playlist,
                        navController = navController,
                        onOpen = { open(entry) },
                        onDismiss = menuState::dismiss,
                    )
                is LibraryEntry.SavedAlbum ->
                    AlbumMenu(
                        originalAlbum = entry.album,
                        navController = navController,
                        onDismiss = menuState::dismiss,
                    )
                is LibraryEntry.FollowedArtist ->
                    ArtistMenu(
                        originalArtist = entry.artist,
                        coroutineScope = scope,
                        onDismiss = menuState::dismiss,
                    )
            }
        }
    }

    fun showSongMenu(song: Song) {
        haptics.longPress()
        menuState.show {
            SongMenu(originalSong = song, navController = navController, onDismiss = menuState::dismiss)
        }
    }
}

@Composable
internal fun rememberLibraryActions(navController: NavController): LibraryActions {
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val scope = rememberCoroutineScope()
    return remember(navController, menuState, haptics, scope) { LibraryActions(navController, menuState, haptics, scope) }
}

/** Um item da lista única, em linha ou na grade. */
@Composable
internal fun LibraryEntryItem(
    entry: LibraryEntry,
    layout: LibraryLayout,
    nowPlaying: LibraryNowPlaying,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val look = entry.look()
    val isActive =
        when (entry) {
            is LibraryEntry.AppPlaylist, is LibraryEntry.AccountPlaylist -> entry.title == nowPlaying.queueTitle
            is LibraryEntry.SavedAlbum -> entry.album.id == nowPlaying.albumId
            is LibraryEntry.FollowedArtist -> false
        }
    if (layout.isGridView) {
        LibraryCell(
            title = entry.title,
            subtitle = look.subtitle,
            onClick = { actions.open(entry) },
            onMenuClick = { actions.showMenu(entry) },
            modifier = modifier,
            imageUrl = look.imageUrl,
            iconRes = look.iconRes,
            isRound = look.isRound,
            isActive = isActive,
            isDimmed = look.isDimmed,
            transformKey = look.transformKey,
        )
    } else {
        LibraryRow(
            title = entry.title,
            subtitle = look.subtitle,
            margin = layout.margin,
            onClick = { actions.open(entry) },
            modifier = modifier,
            imageUrl = look.imageUrl,
            iconRes = look.iconRes,
            isRound = look.isRound,
            isActive = isActive,
            isDimmed = look.isDimmed,
            transformKey = look.transformKey,
            onMenuClick = { actions.showMenu(entry) },
            trailing = trailing,
        )
    }
}

private class EntryLook(
    val subtitle: String,
    val imageUrl: String?,
    @param:DrawableRes val iconRes: Int,
    val transformKey: String,
    val isRound: Boolean = false,
    val isDimmed: Boolean = false,
)

@Composable
private fun LibraryEntry.look(): EntryLook =
    when (this) {
        is LibraryEntry.AppPlaylist -> {
            val source =
                stringResource(
                    when (playlist.playlist.playlistSource()) {
                        PlaylistSource.SPOTIFY -> R.string.library_entry_spotify_playlist
                        PlaylistSource.YOUTUBE -> R.string.library_entry_youtube_playlist
                        PlaylistSource.PERSONAL -> R.string.library_entry_playlist
                    },
                )
            // A playlist que só existe no YouTube não tem músicas no banco: vale o número da conta.
            val count = playlist.songCount.takeIf { it > 0 } ?: playlist.playlist.remoteSongCount ?: 0
            EntryLook(
                subtitle = joinByBullet(source, pluralStringResource(R.plurals.n_song, count, count)),
                imageUrl = playlist.thumbnails.firstOrNull(),
                iconRes = R.drawable.queue_music,
                transformKey = "playlist-${if (playlist.isOnlineOnly()) playlist.playlist.browseId else playlist.id}",
                isDimmed = playlist.playlist.isHidden,
            )
        }

        is LibraryEntry.AccountPlaylist -> {
            val count = playlist.tracks?.total ?: 0
            EntryLook(
                subtitle =
                    joinByBullet(
                        stringResource(R.string.library_entry_spotify_playlist),
                        if (count > 0) pluralStringResource(R.plurals.n_song, count, count) else null,
                    ),
                imageUrl = SpotifyMapper.getPlaylistThumbnail(playlist),
                iconRes = R.drawable.queue_music,
                transformKey = "playlist-${playlist.id}",
            )
        }

        is LibraryEntry.SavedAlbum ->
            EntryLook(
                subtitle = joinByBullet(stringResource(R.string.library_entry_album), album.artists.joinToString { it.name }),
                imageUrl = album.album.thumbnailUrl,
                iconRes = R.drawable.album,
                transformKey = "album-${album.id}",
            )

        is LibraryEntry.FollowedArtist ->
            EntryLook(
                subtitle = stringResource(R.string.artist_subtitle),
                imageUrl = artist.artist.thumbnailUrl,
                iconRes = R.drawable.person,
                transformKey = "artist-${artist.id}",
                isRound = true,
            )
    }

/** Curtidas da conta do Spotify, presas no topo porque não são uma playlist de verdade. */
@Composable
internal fun SpotifyLikedItem(
    total: Int,
    layout: LibraryLayout,
    nowPlaying: LibraryNowPlaying,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
) {
    val title = stringResource(R.string.spotify_liked_songs)
    LibraryRow(
        title = title,
        subtitle =
            joinByBullet(
                stringResource(R.string.spotify_integration),
                if (total > 0) pluralStringResource(R.plurals.n_song, total, total) else null,
            ),
        margin = layout.margin,
        onClick = onOpen,
        iconRes = R.drawable.favorite,
        isActive = title == nowPlaying.queueTitle,
        transformKey = SPOTIFY_LIKED_TRANSFORM_KEY,
        trailing = {
            LibraryToolButton(iconRes = R.drawable.play, label = stringResource(R.string.play), onClick = onPlay)
        },
    )
}

@Composable
internal fun rememberPlaySpotifyLiked(): () -> Unit {
    val connection = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.spotify_liked_songs)
    return remember(connection, scope, title) {
        {
            connection?.let { player ->
                scope.launch {
                    val firstTrack = Spotify.likedSongs(limit = 1, offset = 0).getOrNull()?.items?.firstOrNull()?.track
                    player.playQueue(
                        SpotifyLikedSongsQueue(
                            title = title,
                            preloadItem = firstTrack?.let { SpotifyPlaybackResolver.resolveToMetadata(it) },
                        ),
                    )
                }
            }
        }
    }
}

/** Sobe a página quando a aba Biblioteca é tocada de novo. */
@Composable
internal fun ScrollToTopEffect(signal: Int, state: LazyGridState) {
    LaunchedEffect(signal) {
        if (signal > 0) state.animateScrollToItem(0)
    }
}
