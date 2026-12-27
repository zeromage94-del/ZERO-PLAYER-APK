/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.SpotifyPageTargets
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.spotifyAwareQueue
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SpotifyAlbumMenu
import re.muwmix.yuma.ui.menu.SpotifyArtistMenu
import re.muwmix.yuma.ui.menu.SpotifyPlaylistMenu
import re.muwmix.yuma.ui.menu.SpotifyTrackMenu
import re.muwmix.yuma.ui.menu.YouTubeAlbumMenu
import re.muwmix.yuma.ui.menu.YouTubeArtistMenu
import re.muwmix.yuma.ui.menu.YouTubePlaylistMenu
import re.muwmix.yuma.ui.menu.YouTubeSongMenu
import re.muwmix.yuma.ui.screens.library.LibraryActions
import re.muwmix.yuma.ui.screens.library.LibraryEntryItem
import re.muwmix.yuma.ui.screens.library.LibraryLayout
import re.muwmix.yuma.ui.screens.library.LibraryNowPlaying
import re.muwmix.yuma.ui.screens.library.LibraryRow
import re.muwmix.yuma.ui.screens.library.LibrarySongRow
import re.muwmix.yuma.ui.screens.playlist.isResolvedAs
import re.muwmix.yuma.utils.joinByBullet

/** Abrir, tocar e mostrar o menu de cada resultado, igual ao digitar e na página de resultados. */
@Stable
internal class SearchActions(
    private val navController: NavController,
    private val connection: PlayerConnection?,
    private val database: MusicDatabase,
    private val menuState: MenuState,
    private val haptics: YumaHaptics,
    private val scope: CoroutineScope,
    private val onArtistNotFound: () -> Unit,
    private val onPlayed: () -> Unit,
) {
    fun open(item: YTItem) {
        when (item) {
            is SongItem -> play(item)
            is AlbumItem -> navController.navigate("album/${item.id}")
            is ArtistItem -> navController.navigate("artist/${item.id}")
            is PlaylistItem -> navController.navigate("online_playlist/${item.id}")
        }
    }

    fun showMenu(item: YTItem) {
        haptics.longPress()
        menuState.show {
            when (item) {
                is SongItem -> YouTubeSongMenu(song = item, navController = navController, onDismiss = menuState::dismiss)
                is AlbumItem -> YouTubeAlbumMenu(albumItem = item, navController = navController, onDismiss = menuState::dismiss)
                is ArtistItem -> YouTubeArtistMenu(artist = item, onDismiss = menuState::dismiss)
                is PlaylistItem -> YouTubePlaylistMenu(playlist = item, coroutineScope = scope, onDismiss = menuState::dismiss)
            }
        }
    }

    fun open(found: SpotifyFound) {
        when (found) {
            is SpotifyFound.Track -> play(found.track)
            is SpotifyFound.Album -> navController.navigate("spotify_album/${found.album.id}")
            is SpotifyFound.Playlist -> navController.navigate("spotify_playlist/${found.playlist.id}")
            is SpotifyFound.Artist -> openArtist(found.artist)
        }
    }

    fun showMenu(found: SpotifyFound) {
        haptics.longPress()
        menuState.show {
            val open = { open(found) }
            when (found) {
                is SpotifyFound.Track ->
                    SpotifyTrackMenu(track = found.track, navController = navController, onPlay = open, onDismiss = menuState::dismiss)
                is SpotifyFound.Album ->
                    SpotifyAlbumMenu(album = found.album, navController = navController, onOpen = open, onDismiss = menuState::dismiss)
                is SpotifyFound.Artist ->
                    SpotifyArtistMenu(artist = found.artist, navController = navController, onOpen = open, onDismiss = menuState::dismiss)
                is SpotifyFound.Playlist ->
                    SpotifyPlaylistMenu(playlist = found.playlist, navController = navController, onOpen = open, onDismiss = menuState::dismiss)
            }
        }
    }

    private fun play(song: SongItem) {
        val player = connection ?: return
        if (song.id == player.mediaMetadata.value?.id) {
            player.player.togglePlayPause()
        } else {
            player.playQueue(YouTubeQueue.radio(song.toMediaMetadata()))
        }
        onPlayed()
    }

    private fun play(track: SpotifyTrack) {
        val player = connection ?: return
        if (track.isResolvedAs(player.mediaMetadata.value)) {
            player.player.togglePlayPause()
        } else {
            // Entra na fila na hora e a versão certa é procurada ao tocar, como nas playlists do Spotify.
            val metadata = track.toPlaceholderMetadata() ?: return
            player.playQueue(spotifyAwareQueue(title = track.name, items = listOf(metadata)))
        }
        onPlayed()
    }

    private fun openArtist(artist: SpotifyArtist) {
        scope.launch {
            val id = SpotifyPageTargets.artistId(songId = "", artistId = artist.id, artistName = artist.name, database = database)
            if (id != null) navController.navigate("artist/$id") else onArtistNotFound()
        }
    }
}

@Composable
internal fun rememberSearchActions(
    navController: NavController,
    onPlayed: () -> Unit = {},
): SearchActions {
    val connection = LocalPlayerConnection.current
    val database = LocalDatabase.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val currentOnPlayed by rememberUpdatedState(onPlayed)
    return remember(navController, connection, database, menuState, haptics, scope, context) {
        SearchActions(
            navController = navController,
            connection = connection,
            database = database,
            menuState = menuState,
            haptics = haptics,
            scope = scope,
            onArtistNotFound = { Toast.makeText(context, R.string.page_not_found_on_youtube, Toast.LENGTH_SHORT).show() },
            onPlayed = { currentOnPlayed() },
        )
    }
}

/** Resultado do YouTube Music: música com duração e selos, ou capa com o tipo do item embaixo. */
@Composable
internal fun YouTubeResultRow(
    item: YTItem,
    margin: Dp,
    nowPlaying: LibraryNowPlaying,
    actions: SearchActions,
    showViews: Boolean = false,
) {
    val onClick = { actions.open(item) }
    val onMenuClick = { actions.showMenu(item) }
    when (item) {
        is SongItem ->
            YumaTrackRow(
                title = item.title,
                subtitle = joinByBullet(item.artists.joinToString { it.name }, item.viewCountText.takeIf { showViews }),
                thumbnailUrl = item.thumbnail,
                durationMs = (item.duration ?: 0) * 1000L,
                album = item.album?.name,
                isExplicit = item.explicit,
                onClick = onClick,
                onLongClick = onMenuClick,
                onMenuClick = onMenuClick,
                isActive = item.id == nowPlaying.songId,
                isPlaying = item.id == nowPlaying.songId && nowPlaying.isPlaying,
                showSongIconPlaceholder = true,
                modifier = Modifier.trackMargin(margin),
            )

        is AlbumItem ->
            LibraryRow(
                title = item.title,
                subtitle =
                    joinByBullet(
                        stringResource(R.string.library_entry_album),
                        item.artists?.joinToString { it.name },
                        item.year?.toString(),
                    ),
                margin = margin,
                onClick = onClick,
                imageUrl = item.thumbnail,
                iconRes = R.drawable.album,
                isActive = item.id == nowPlaying.albumId,
                transformKey = "album-${item.id}",
                onMenuClick = onMenuClick,
            )

        is ArtistItem ->
            LibraryRow(
                title = item.title,
                subtitle = stringResource(R.string.artist_subtitle),
                margin = margin,
                onClick = onClick,
                imageUrl = item.thumbnail,
                iconRes = R.drawable.person,
                isRound = true,
                transformKey = "artist-${item.id}",
                onMenuClick = onMenuClick,
            )

        is PlaylistItem ->
            LibraryRow(
                title = item.title,
                subtitle = joinByBullet(stringResource(R.string.library_entry_playlist), item.author?.name, item.songCountText),
                margin = margin,
                onClick = onClick,
                imageUrl = item.thumbnail,
                transformKey = "playlist-${item.id}",
                onMenuClick = onMenuClick,
            )
    }
}

/** Resultado do Spotify, com o mesmo desenho dos outros. */
@Composable
internal fun SpotifyResultRow(
    found: SpotifyFound,
    margin: Dp,
    playing: MediaMetadata?,
    nowPlaying: LibraryNowPlaying,
    actions: SearchActions,
) {
    val onClick = { actions.open(found) }
    val onMenuClick = { actions.showMenu(found) }
    when (found) {
        is SpotifyFound.Track -> {
            val track = found.track
            val isActive = remember(track, playing) { track.isResolvedAs(playing) }
            YumaTrackRow(
                title = track.name,
                subtitle = track.artists.joinToString { it.name },
                thumbnailUrl = SpotifyMapper.getTrackThumbnailMedium(track),
                durationMs = track.durationMs.toLong(),
                album = track.album?.name,
                isExplicit = track.explicit,
                onClick = onClick,
                onLongClick = onMenuClick,
                onMenuClick = onMenuClick,
                isActive = isActive,
                isPlaying = isActive && nowPlaying.isPlaying,
                showSongIconPlaceholder = true,
                modifier = Modifier.trackMargin(margin),
            )
        }

        is SpotifyFound.Album ->
            LibraryRow(
                title = found.album.name,
                subtitle =
                    joinByBullet(
                        stringResource(R.string.library_entry_album),
                        found.album.artists.joinToString { it.name },
                        found.album.releaseDate?.take(4),
                    ),
                margin = margin,
                onClick = onClick,
                imageUrl = SpotifyMapper.getAlbumThumbnail(found.album),
                iconRes = R.drawable.album,
                isActive = found.album.id == nowPlaying.albumId,
                transformKey = "album-${found.album.id}",
                onMenuClick = onMenuClick,
            )

        is SpotifyFound.Artist ->
            LibraryRow(
                title = found.artist.name,
                subtitle = stringResource(R.string.artist_subtitle),
                margin = margin,
                onClick = onClick,
                imageUrl = SpotifyMapper.getArtistThumbnail(found.artist),
                iconRes = R.drawable.person,
                isRound = true,
                onMenuClick = onMenuClick,
            )

        is SpotifyFound.Playlist -> {
            val count = found.playlist.tracks?.total ?: 0
            LibraryRow(
                title = found.playlist.name,
                subtitle =
                    joinByBullet(
                        stringResource(R.string.library_entry_playlist),
                        found.playlist.owner?.displayName,
                        if (count > 0) pluralStringResource(R.plurals.n_song, count, count) else null,
                    ),
                margin = margin,
                onClick = onClick,
                imageUrl = SpotifyMapper.getPlaylistThumbnail(found.playlist),
                transformKey = "playlist-${found.playlist.id}",
                onMenuClick = onMenuClick,
            )
        }
    }
}

/** Resultado que já é do usuário. [onPlaySong] recebe a música tocada. */
@Composable
internal fun LibraryHitRow(
    hit: LibraryHit,
    layout: LibraryLayout,
    nowPlaying: LibraryNowPlaying,
    actions: LibraryActions,
    onPlaySong: (Song) -> Unit,
) {
    when (hit) {
        is LibraryHit.Entry -> LibraryEntryItem(hit.entry, layout, nowPlaying, actions)
        is LibraryHit.Track -> LibrarySongRow(hit.song, layout, nowPlaying, actions) { onPlaySong(hit.song) }
    }
}

// A linha de música já tem 16 dp de margem própria; em telas largas a página pede 24 dp.
private fun Modifier.trackMargin(margin: Dp): Modifier = padding(horizontal = (margin - 16.dp).coerceAtLeast(0.dp))
