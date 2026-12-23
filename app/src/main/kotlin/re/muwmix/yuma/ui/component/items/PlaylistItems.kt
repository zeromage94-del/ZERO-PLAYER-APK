/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.ListThumbnailSize
import re.muwmix.yuma.constants.YumaThumbnailCornerRadius
import re.muwmix.yuma.db.entities.Playlist

@Composable
fun PlaylistListItem(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    autoPlaylist: Boolean = false,
    badges: @Composable RowScope.() -> Unit = {},
    trailingContent: @Composable RowScope.() -> Unit = {},
) = ListItem(
    title = playlist.playlist.name,
    subtitle =
        if (autoPlaylist) {
            ""
        } else {
            val remoteSongCount = playlist.playlist.remoteSongCount
            if (playlist.songCount == 0 && remoteSongCount != null) {
                pluralStringResource(
                    R.plurals.n_song,
                    remoteSongCount,
                    remoteSongCount,
                )
            } else {
                pluralStringResource(
                    R.plurals.n_song,
                    playlist.songCount,
                    playlist.songCount,
                )
            }
        },
    badges = badges,
    thumbnailContent = {
        PlaylistThumbnail(
            thumbnails = playlist.thumbnails,
            size = ListThumbnailSize,
            placeHolder = {
                val painter =
                    when (playlist.playlist.name) {
                        stringResource(R.string.liked) -> R.drawable.favorite_border
                        stringResource(R.string.offline) -> R.drawable.offline
                        stringResource(R.string.cached_playlist) -> R.drawable.cached
                        else -> if (autoPlaylist) R.drawable.trending_up else R.drawable.queue_music
                    }
                Icon(
                    painter = painterResource(painter),
                    contentDescription = null,
                    tint = LocalContentColor.current.copy(alpha = 0.8f),
                    modifier = Modifier.size(ListThumbnailSize / 2),
                )
            },
            shape = RoundedCornerShape(YumaThumbnailCornerRadius),
        )
    },
    trailingContent = trailingContent,
    modifier = modifier,
)
