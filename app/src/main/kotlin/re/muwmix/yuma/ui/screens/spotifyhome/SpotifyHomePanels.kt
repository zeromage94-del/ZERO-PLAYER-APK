/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.spotifyhome

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import re.muwmix.yuma.models.SpotifyRecentItem
import re.muwmix.yuma.ui.screens.home.HomeShortcutCell
import re.muwmix.yuma.ui.screens.home.HomeShortcutCount
import re.muwmix.yuma.ui.screens.home.HomeShortcutGrid

/** O que tocou por último na conta do Spotify, como atalhos no topo do Início. */
@Composable
internal fun SpotifyRecentPanel(
    recentItems: List<SpotifyRecentItem>,
    playingFrom: String?,
    onPlaylistClick: (SpotifyRecentItem.Playlist) -> Unit,
    onAlbumClick: (SpotifyRecentItem.Album) -> Unit,
    onPlaylistLongClick: (SpotifyRecentItem.Playlist) -> Unit,
    onAlbumLongClick: (SpotifyRecentItem.Album) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (recentItems.isEmpty()) return
    HomeShortcutGrid(items = recentItems.take(HomeShortcutCount), modifier = modifier) { item ->
        when (item) {
            is SpotifyRecentItem.Playlist ->
                HomeShortcutCell(
                    title = item.title,
                    imageUrl = item.thumbnailUrl,
                    isArtist = false,
                    onClick = { onPlaylistClick(item) },
                    onLongClick = { onPlaylistLongClick(item) },
                    transformKey = "playlist-${item.id}",
                    isActive = item.title == playingFrom,
                )
            is SpotifyRecentItem.Album ->
                HomeShortcutCell(
                    title = item.title,
                    imageUrl = item.thumbnailUrl,
                    isArtist = false,
                    onClick = { onAlbumClick(item) },
                    onLongClick = { onAlbumLongClick(item) },
                    transformKey = "album-${item.id}",
                    isActive = item.title == playingFrom,
                )
        }
    }
}
