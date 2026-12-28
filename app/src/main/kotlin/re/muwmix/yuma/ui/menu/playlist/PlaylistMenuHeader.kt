/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu.playlist

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewAction
import re.muwmix.yuma.ui.component.NewActionGrid
import re.muwmix.yuma.ui.component.PlaylistListItem
import re.muwmix.yuma.ui.menu.alignMenuHeader

@Composable
internal fun PlaylistMenuHeader(
    playlist: Playlist,
    dbPlaylist: Playlist?,
    database: MusicDatabase,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent,
        modifier = Modifier.alignMenuHeader().fillMaxWidth(),
    ) {
        PlaylistListItem(
            playlist = playlist,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            trailingContent = {
                if (playlist.playlist.isEditable != true) {
                    IconButton(
                        onClick = {
                            database.query {
                                dbPlaylist?.playlist?.toggleLike()?.let { update(it) }
                            }
                        },
                    ) {
                        Icon(
                            painter =
                                painterResource(
                                    if (dbPlaylist?.playlist?.bookmarkedAt != null) {
                                        R.drawable.favorite
                                    } else {
                                        R.drawable.favorite_border
                                    },
                                ),
                            tint =
                                if (dbPlaylist?.playlist?.bookmarkedAt != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    LocalContentColor.current
                                },
                            contentDescription = stringResource(if (dbPlaylist?.playlist?.bookmarkedAt != null) R.string.action_remove_like else R.string.action_like),
                        )
                    }
                }
            },
        )
    }
}

@Composable
internal fun PlaylistMenuActionGrid(
    songs: List<Song>,
    playlist: Playlist,
    dbPlaylist: Playlist?,
    playerConnection: PlayerConnection,
    context: Context,
    onDismiss: () -> Unit,
) {
    val playText = stringResource(R.string.play)
    val shuffleText = stringResource(R.string.shuffle)
    val shareText = stringResource(R.string.share)

    // uma playlist que só existe no app não tem endereço: sem ele o botão não aparece
    val shareLink = (dbPlaylist ?: playlist).playlist.let { entity ->
        entity.shareLink ?: entity.spotifyId?.let { "https://open.spotify.com/playlist/$it" }
    }

    val primaryActions =
        remember(
            songs,
            playText,
            shuffleText,
            shareText,
            playlist.playlist.name,
            shareLink,
            onDismiss,
            playerConnection,
        ) {
            listOfNotNull(
                NewAction(
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.play),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    text = playText,
                    onClick = {
                        onDismiss()
                        if (songs.isNotEmpty()) {
                            playerConnection.playQueue(
                                ListQueue(
                                    title = playlist.playlist.name,
                                    items = songs.map(Song::toMediaItem),
                                ),
                            )
                        }
                    },
                ),
                NewAction(
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.shuffle),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    text = shuffleText,
                    onClick = {
                        onDismiss()
                        if (songs.isNotEmpty()) {
                            playerConnection.playQueue(
                                ListQueue(
                                    title = playlist.playlist.name,
                                    items = songs.shuffled().map(Song::toMediaItem),
                                ),
                            )
                        }
                    },
                ),
                shareLink?.let { link ->
                    NewAction(
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.ic_share),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        text = shareText,
                        onClick = {
                            onDismiss()
                            val intent =
                                Intent().apply {
                                    action = Intent.ACTION_SEND
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, link)
                                }
                            context.startActivity(Intent.createChooser(intent, null))
                        },
                    )
                },
            )
        }

    MenuSurfaceSection {
        NewActionGrid(actions = primaryActions)
    }
}
