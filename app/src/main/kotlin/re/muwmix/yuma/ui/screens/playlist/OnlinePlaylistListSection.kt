/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.ui.component.SwipeToSongBox
import re.muwmix.yuma.ui.component.YumaEmptyState
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.longListItemAnimation
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.utils.formatCompactCount
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.utils.rememberPreference

fun filterPlaylistSongs(
    songs: List<SongItem>,
    query: String,
): List<Pair<Int, SongItem>> {
    val searchQuery = query.trim()
    if (searchQuery.isEmpty()) {
        return songs.mapIndexed { index, song -> index to song }
    }
    return songs
        .mapIndexed { index, song -> index to song }
        .filter { (_, song) ->
            song.title.contains(searchQuery, ignoreCase = true) ||
                song.artists.fastAny { it.name.contains(searchQuery, ignoreCase = true) }
        }
}

fun LazyListScope.onlinePlaylistEmptyItem() {
    item(key = ONLINE_PLAYLIST_KEY_EMPTY, contentType = CONTENT_TYPE_ONLINE_PLAYLIST_EMPTY) {
        YumaEmptyState(
            title = stringResource(R.string.empty_playlist),
            subtitle = stringResource(R.string.empty_playlist_desc),
        )
    }
}

fun LazyListScope.onlinePlaylistSongItems(
    wrappedSongs: List<WrappedSongItem>,
    viewCounts: Map<String, Int>,
    activeMediaId: String?,
    isPlaying: Boolean,
    selection: Boolean,
    hideExplicit: Boolean,
    actions: OnlinePlaylistActions,
) {
    items(
        items = wrappedSongs,
        key = { onlinePlaylistSongKey(it) },
        contentType = { CONTENT_TYPE_ONLINE_PLAYLIST_SONG },
    ) { song ->
        OnlinePlaylistSongRow(
            song = song,
            viewCounts = viewCounts,
            activeMediaId = activeMediaId,
            isPlaying = isPlaying,
            selection = selection,
            hideExplicit = hideExplicit,
            actions = actions,
        )
    }
}

@Composable
fun LazyItemScope.OnlinePlaylistSongRow(
    song: WrappedSongItem,
    viewCounts: Map<String, Int>,
    activeMediaId: String?,
    isPlaying: Boolean,
    selection: Boolean,
    hideExplicit: Boolean,
    actions: OnlinePlaylistActions,
    modifier: Modifier = Modifier,
) {
    val database = LocalDatabase.current
    val songItem = song.item.second
    val swipeEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)
    val isFavorite by remember(songItem.id) {
        database.song(songItem.id).map { it?.song?.liked == true }
    }.collectAsStateWithLifecycle(initialValue = false)

    val viewCountText =
        viewCounts[songItem.id]?.let { count ->
            formatCompactCount(count.toLong())
        }
    val subtitle =
        joinByBullet(
            songItem.artists.joinToString { it.name },
            viewCountText,
        )

    @Composable
    fun rowContent(rowModifier: Modifier) {
        YumaTrackRow(
            title = songItem.title,
            subtitle = subtitle,
            thumbnailUrl = songItem.thumbnail,
            durationMs = (songItem.duration ?: 0) * 1000L,
            isExplicit = songItem.explicit,
            onClick = { actions.onSongClick(song) },
            onLongClick = { actions.onSongLongClick(song) },
            onMenuClick = { actions.onSongMenu(songItem) },
            enabled = !hideExplicit || !songItem.explicit,
            isActive = activeMediaId == songItem.id,
            isPlaying = isPlaying,
            isSelected = song.isSelected && selection,
            isLiked = isFavorite,
            onToggleLike = { actions.onSongToggleLike(songItem) },
            modifier = rowModifier,
        )
    }

    if (swipeEnabled) {
        SwipeToSongBox(
            mediaItem = songItem.toMediaItem(),
            modifier = modifier.fillMaxWidth().then(longListItemAnimation()),
        ) {
            rowContent(Modifier)
        }
    } else {
        rowContent(modifier.then(longListItemAnimation()))
    }
}

fun LazyListScope.onlinePlaylistLoadingMoreItem() {
    item(key = ONLINE_PLAYLIST_KEY_LOADING_MORE, contentType = CONTENT_TYPE_ONLINE_PLAYLIST_LOADING_MORE) {
        ShimmerHost { repeat(2) { ListItemPlaceHolder() } }
    }
}

fun LazyListScope.onlinePlaylistErrorItem(
    error: String?,
    onRetry: () -> Unit,
) {
    val isPrivatePlaylist = error?.contains("PLAYLIST_PRIVATE") == true
    item(key = ONLINE_PLAYLIST_KEY_ERROR, contentType = CONTENT_TYPE_ONLINE_PLAYLIST_ERROR) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isPrivatePlaylist) {
                Image(
                    painter = painterResource(R.drawable.zero_private_seal),
                    contentDescription = null,
                    modifier = Modifier.size(120.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.playlist_private_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.playlist_private_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text =
                        if (error != null) {
                            stringResource(R.string.error_unknown)
                        } else {
                            stringResource(R.string.playlist_not_found)
                        },
                    style = MaterialTheme.typography.titleLarge,
                    color =
                        if (error != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text =
                        if (error != null) {
                            error
                        } else {
                            stringResource(R.string.playlist_not_found_desc)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }
    }
}
