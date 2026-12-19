/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist.spotify

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.component.SwipeToSongBox
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.enqueueSpotifyTrack
import re.muwmix.yuma.ui.screens.playlist.isResolvedAs
import re.muwmix.yuma.ui.utils.resize
import re.muwmix.yuma.utils.isTrackLiked
import re.muwmix.yuma.utils.rememberPreference

@Composable
internal fun SpotifyPlaylistTrackRow(
    track: SpotifyTrack,
    isActive: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val swipeEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)

    @Composable
    fun rowContent(rowModifier: Modifier) {
        YumaTrackRow(
            title = track.name,
            subtitle = track.artists.joinToString { it.name },
            thumbnailUrl = SpotifyMapper.getTrackThumbnailMedium(track)?.resize(160, 160),
            durationMs = track.durationMs.toLong(),
            isExplicit = track.explicit,
            onClick = onClick,
            onLongClick = onLongClick,
            onMenuClick = onLongClick,
            isLiked = isLiked,
            onToggleLike = onToggleLike,
            isActive = isActive,
            isPlaying = isPlaying,
            showSongIconPlaceholder = true,
            modifier = rowModifier,
        )
    }

    if (swipeEnabled) {
        val playerConnection = LocalPlayerConnection.current
        val database = playerConnection?.service?.database ?: LocalDatabase.current
        val scope = rememberCoroutineScope()
        SwipeToSongBox(
            modifier = modifier,
            onPlayNext = { enqueueSpotifyTrack(scope, track, database, playerConnection, playNext = true) },
            onAddToQueue = { enqueueSpotifyTrack(scope, track, database, playerConnection, playNext = false) },
        ) {
            rowContent(Modifier)
        }
    } else {
        rowContent(modifier)
    }
}

internal fun LazyListScope.spotifyPlaylistTrackRows(
    filteredTracks: List<SpotifyTrack>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    likedKeys: Set<String> = emptySet(),
    onToggleLike: ((SpotifyTrack) -> Unit)? = null,
    onTrackLongClick: ((SpotifyTrack) -> Unit)? = null,
    onTrackClick: (track: SpotifyTrack, index: Int, isActive: Boolean) -> Unit,
) {
    itemsIndexed(
        items = filteredTracks,
        key = { index, track -> "spotify_track_${track.id}_$index" },
        contentType = { _, _ -> "spotify_track" },
    ) { index, track ->
        val trackIsActive =
            remember(track, mediaMetadata) {
                track.isResolvedAs(mediaMetadata)
            }
        val isLiked = remember(track, likedKeys) { likedKeys.isTrackLiked(track) }

        SpotifyPlaylistTrackRow(
            track = track,
            isActive = trackIsActive,
            isPlaying = isPlaying,
            isLiked = isLiked,
            onToggleLike = onToggleLike?.let { toggle -> { toggle(track) } },
            onLongClick = onTrackLongClick?.let { cb -> { cb(track) } },
            onClick = {
                onTrackClick(track, index, trackIsActive)
            },
        )
    }
}
