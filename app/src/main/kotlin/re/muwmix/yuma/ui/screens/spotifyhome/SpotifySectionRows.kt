/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.spotifyhome

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.spotify.SpotifyFromListening
import re.muwmix.yuma.spotify.SpotifyHomeSection
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.component.YouTubeGridItem
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.trackRowHeight
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.screens.home.HomeLayoutConfig
import re.muwmix.yuma.ui.theme.coverBorder
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.utils.isTrackLiked

@Composable
internal fun resolveSpotifySectionTitle(section: SpotifyHomeSection): String {
    val title = section.title
    return when {
        title.startsWith("spotify_because_you_like:") -> {
            val artistName = title.removePrefix("spotify_because_you_like:")
            stringResource(R.string.spotify_because_you_like, artistName)
        }
        title.startsWith(SpotifyFromListening.SIMILAR_PREFIX) ->
            stringResource(R.string.spotify_because_you_listen, title.removePrefix(SpotifyFromListening.SIMILAR_PREFIX))
        title == SpotifyFromListening.NEW_RELEASES -> stringResource(R.string.spotify_from_listening_releases)
        title == "spotify_top_tracks" -> stringResource(R.string.spotify_top_tracks)
        title == "spotify_top_artists" -> stringResource(R.string.spotify_top_artists)
        title == "spotify_made_for_you" -> stringResource(R.string.spotify_made_for_you)
        title == "spotify_discover" -> stringResource(R.string.spotify_discover)
        title == "spotify_your_playlists" -> stringResource(R.string.spotify_your_playlists)
        title == "spotify_new_releases" -> stringResource(R.string.spotify_new_releases)
        title == "spotify_recently_played_tracks" -> stringResource(R.string.recently_played)
        else -> title
    }
}

@Composable
internal fun SpotifyTrackSectionRow(
    tracks: List<SpotifyTrack>,
    horizontalItemWidth: Dp,
    onTrackClick: (SpotifyTrack) -> Unit,
    modifier: Modifier = Modifier,
    likedKeys: Set<String> = emptySet(),
    activeTrackId: String? = null,
    onToggleLike: ((SpotifyTrack) -> Unit)? = null,
    onTrackLongClick: ((SpotifyTrack) -> Unit)? = null,
) {
    // Antes: células de 240 dp com coração e menu deixavam ~50 dp para o título ("do i …", "2:4") e
    // linhas de 128 dp para itens de 70 dp (vãos enormes). Agora cada célula ocupa quase a largura da
    // tela (a próxima coluna aparece na borda) e a altura segue a da linha.
    val rows = tracks.size.coerceIn(1, SpotifyTrackRows)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val itemWidth = maxOf(horizontalItemWidth, (maxWidth - 32.dp) * SpotifyTrackWidthFactor)
        LazyHorizontalGrid(
            state = rememberLazyGridState(),
            rows = GridCells.Fixed(rows),
            modifier = Modifier
                .fillMaxWidth()
                .height(trackRowHeight() * rows)
        ) {
            items(
                items = tracks,
                key = { "spotify_track_${it.id}" },
                contentType = { "spotify_track" }
            ) { track ->
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(itemWidth),
                ) {
                    val isLiked = remember(track, likedKeys) { likedKeys.isTrackLiked(track) }
                    val openTrackMenu = onTrackLongClick?.let { cb -> { cb(track) } }
                    YumaTrackRow(
                        title = track.name,
                        subtitle = track.artists.joinToString { it.name },
                        thumbnailUrl = SpotifyMapper.getTrackThumbnailMedium(track),
                        durationMs = track.durationMs.toLong(),
                        isExplicit = track.explicit,
                        onClick = { onTrackClick(track) },
                        onLongClick = openTrackMenu,
                        onMenuClick = openTrackMenu,
                        isLiked = isLiked,
                        onToggleLike = onToggleLike?.let { toggle -> { toggle(track) } },
                        showSongIconPlaceholder = true,
                        isActive = track.id == activeTrackId,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private const val SpotifyTrackRows = 4
private const val SpotifyTrackWidthFactor = 0.9f

/** Três artistas e meio num celular comum. */
private val SpotifyArtistSize = 104.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpotifyArtistSectionRow(
    artists: List<SpotifyArtist>,
    onArtistClick: (SpotifyArtist) -> Unit,
    modifier: Modifier = Modifier,
    onArtistLongClick: ((SpotifyArtist) -> Unit)? = null,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        items(
            items = artists,
            key = { "spotify_artist_${it.id}" },
            contentType = { "spotify_artist" }
        ) { artist ->
            val thumbnail = remember(artist.id) {
                SpotifyMapper.getArtistThumbnail(artist)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(SpotifyArtistSize)
                    .containerTransformSource(
                        key = "artist-${artist.id}",
                        coverUrl = thumbnail,
                    )
                    .yumaClickable(
                        onLongClick = onArtistLongClick?.let { cb -> { cb(artist) } },
                        onClick = { onArtistClick(artist) },
                    ),
            ) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(SpotifyArtistSize)
                        .clip(CircleShape)
                        .coverBorder(shape = CircleShape),
                )
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpotifyAlbumSectionRow(
    albums: List<SpotifyAlbum>,
    onAlbumClick: (SpotifyAlbum) -> Unit,
    onPlayAlbum: (SpotifyAlbum) -> Unit,
    modifier: Modifier = Modifier,
    onAlbumLongClick: ((SpotifyAlbum) -> Unit)? = null,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = HomeLayoutConfig.shelfHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(HomeLayoutConfig.shelfSpacing),
        modifier = modifier,
    ) {
        items(
            items = albums,
            key = { "spotify_album_${it.id}" },
            contentType = { "spotify_album" }
        ) { album ->
            val albumItem = remember(album.id) {
                AlbumItem(
                    browseId = album.id,
                    playlistId = album.id,
                    title = album.name,
                    artists = album.artists.map { Artist(it.name, it.id) },
                    thumbnail = SpotifyMapper.getAlbumThumbnail(album).orEmpty(),
                )
            }
            YouTubeGridItem(
                item = albumItem,
                isActive = false,
                isPlaying = false,
                fillMaxWidth = true,
                onPlayClick = { onPlayAlbum(album) },
                modifier = Modifier
                    .width(150.dp)
                    .containerTransformSource(
                        key = "album-${album.id}",
                        coverUrl = albumItem.thumbnail,
                    )
                    .yumaClickable(
                        onLongClick = onAlbumLongClick?.let { cb -> { cb(album) } },
                        onClick = { onAlbumClick(album) },
                    ),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpotifyPlaylistSectionRow(
    playlists: List<SpotifyPlaylist>,
    onPlaylistClick: (SpotifyPlaylist) -> Unit,
    onPlayPlaylist: (SpotifyPlaylist) -> Unit,
    modifier: Modifier = Modifier,
    onPlaylistLongClick: ((SpotifyPlaylist) -> Unit)? = null,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = HomeLayoutConfig.shelfHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(HomeLayoutConfig.shelfSpacing),
        modifier = modifier,
    ) {
        items(
            items = playlists,
            key = { "spotify_playlist_${it.id}" },
            contentType = { "spotify_playlist" }
        ) { playlist ->
            val playlistItem = remember(playlist.id) {
                PlaylistItem(
                    id = playlist.id,
                    title = playlist.name,
                    author = playlist.owner?.displayName?.let { Artist(it, null) },
                    // O total que o Início do Spotify manda não é confiável: já veio 200 numa playlist de 28.
                    songCountText = null,
                    thumbnail = SpotifyMapper.getPlaylistThumbnail(playlist).orEmpty(),
                    playEndpoint = null,
                    shuffleEndpoint = null,
                    radioEndpoint = null,
                )
            }
            YouTubeGridItem(
                item = playlistItem,
                isActive = false,
                isPlaying = false,
                fillMaxWidth = true,
                onPlayClick = { onPlayPlaylist(playlist) },
                modifier = Modifier
                    .width(150.dp)
                    .containerTransformSource(
                        key = "playlist-${playlist.id}",
                        coverUrl = playlistItem.thumbnail,
                    )
                    .yumaClickable(
                        onLongClick = onPlaylistLongClick?.let { cb -> { cb(playlist) } },
                        onClick = { onPlaylistClick(playlist) },
                    ),
            )
        }
    }
}
