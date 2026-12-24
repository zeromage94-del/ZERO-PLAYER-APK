/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu.youtube.artist

import android.content.Intent
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewAction
import re.muwmix.yuma.ui.component.NewActionGrid
import re.muwmix.yuma.ui.component.NewMenuItem

@Composable
internal fun YouTubeArtistMenuActionGrid(
    artist: ArtistItem,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val playerConnection = LocalPlayerConnection.current ?: return
    MenuSurfaceSection {
        NewActionGrid(
            actions =
                buildList {
                    artist.radioEndpoint?.let { watchEndpoint ->
                        add(
                            NewAction(
                                icon = {
                                    Icon(
                                        painter = painterResource(R.drawable.radio),
                                        contentDescription = null,
                                        modifier = Modifier.size(28.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                text = stringResource(R.string.start_radio),
                                onClick = {
                                    playerConnection.playQueue(YouTubeQueue(watchEndpoint))
                                    onDismiss()
                                },
                            ),
                        )
                    }

                    artist.shuffleEndpoint?.let { watchEndpoint ->
                        add(
                            NewAction(
                                icon = {
                                    Icon(
                                        painter = painterResource(R.drawable.shuffle),
                                        contentDescription = null,
                                        modifier = Modifier.size(28.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                text = stringResource(R.string.shuffle),
                                onClick = {
                                    playerConnection.playQueue(YouTubeQueue(watchEndpoint))
                                    onDismiss()
                                },
                            ),
                        )
                    }

                    add(
                        NewAction(
                            icon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_share),
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            text = stringResource(R.string.share),
                            onClick = {
                                val intent =
                                    Intent().apply {
                                        action = Intent.ACTION_SEND
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, artist.shareLink)
                                    }
                                context.startActivity(Intent.createChooser(intent, null))
                                onDismiss()
                            },
                        ),
                    )
                },
        )
    }
}

@Composable
internal fun YouTubeArtistMenuOptions(
    artist: ArtistItem,
    libraryArtist: Artist?,
    onDismiss: () -> Unit,
) {
    val database = LocalDatabase.current
    val actionCount = 1
    MenuSurfaceSection {
        NewMenuItem(
            headlineContent = {
                Text(
                    text =
                        if (libraryArtist?.artist?.bookmarkedAt !=
                            null
                        ) {
                            stringResource(R.string.subscribed)
                        } else {
                            stringResource(R.string.subscribe)
                        },
                )
            },
            leadingContent = {
                Icon(
                    painter =
                        painterResource(
                            if (libraryArtist?.artist?.bookmarkedAt != null) {
                                R.drawable.subscribed
                            } else {
                                R.drawable.subscribe
                            },
                        ),
                    contentDescription = null,
                )
            },
            onClick = {
                database.query {
                    val libraryArtist = libraryArtist
                    if (libraryArtist != null) {
                        update(libraryArtist.artist.toggleLike())
                    } else {
                        insert(
                            ArtistEntity(
                                id = artist.id,
                                name = artist.title,
                                channelId = artist.channelId,
                                thumbnailUrl = artist.thumbnail,
                            ).toggleLike(),
                        )
                    }
                }
                onDismiss()
            },
            index = 0,
            count = actionCount,
        )
    }
}
