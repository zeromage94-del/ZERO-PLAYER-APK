/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist.spotify

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadSnapshot
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.screens.collection.CollectionAuthor
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.NewTracksNotice
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.spotifyCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.ui.utils.HeaderDownloadState
import re.muwmix.yuma.utils.joinByBullet

@Composable
internal fun SpotifyPlaylistHeader(
    playlist: SpotifyPlaylist,
    tracks: List<SpotifyTrack>,
    thumbnailUrl: String?,
    /** Faixas que faltam no aparelho pelo ID; nulo enquanto há download em andamento. */
    missingById: Int?,
    newTracksCount: Int,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: () -> Unit,
    onResumeDownload: ((PlaylistDownloadFormat) -> Unit)?,
    onSnapshotChange: (PlaylistDownloadSnapshot?) -> Unit,
) {
    val collectionTracks = remember(tracks) { tracks.map { it.toCollectionTrack() } }
    val total = playlist.tracks?.total ?: tracks.size
    val isFullyLoaded = tracks.size >= total
    CollectionHeaderWithDownload(
        jobId = playlist.id,
        tracks = collectionTracks,
        downloadOf = { queue, files ->
            val byId = if (isFullyLoaded && missingById == 0) HeaderDownloadState.Completed else HeaderDownloadState.None
            spotifyCollectionDownload(byId, queue, files)
        },
        onResume = onResumeDownload,
        onSnapshotChange = onSnapshotChange,
    ) { download, quality ->
        ZeroCollectionHeader(
            title = playlist.name,
            metadata =
                joinByBullet(
                    stringResource(R.string.library_entry_playlist),
                    pluralStringResource(R.plurals.n_song, total, total),
                    collectionDuration(tracks.sumOf { it.durationMs / 1000 }).takeIf { isFullyLoaded },
                ),
            covers = listOfNotNull(thumbnailUrl?.takeIf(String::isNotBlank)),
            authors = listOfNotNull(playlist.owner?.displayName?.takeIf(String::isNotBlank)?.let { CollectionAuthor(it) }),
            quality = quality,
            description = playlist.description,
            onPlay = onPlay.takeIf { tracks.isNotEmpty() },
            onShuffle = onShuffle.takeIf { tracks.isNotEmpty() },
            download = download.takeIf { tracks.isNotEmpty() },
            onDownload = onDownload,
            notice =
                if (newTracksCount > 0 && download == CollectionDownload.Available) {
                    { NewTracksNotice(newTracksCount, onClick = onDownload) }
                } else {
                    null
                },
        )
    }
}
