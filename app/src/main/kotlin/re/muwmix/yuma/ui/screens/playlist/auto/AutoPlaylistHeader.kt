/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist.auto

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.coerceAtLeast
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.mosaicCovers
import re.muwmix.yuma.ui.screens.collection.rememberCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.utils.joinByBullet

/** Cabeçalho das listas que o app monta sozinho: curtidas e mais tocadas. */
@Composable
internal fun AutoPlaylistHeader(
    title: String,
    songs: List<Song>,
    @DrawableRes iconRes: Int,
    jobId: String,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: (CollectionDownload) -> Unit,
    onResumeDownload: ((PlaylistDownloadFormat) -> Unit)?,
) {
    val songIds = remember(songs) { songs.map { it.id } }
    val tracks = remember(songs) { songs.map { it.toCollectionTrack() } }
    val hasSongs = songs.isNotEmpty()
    CollectionHeaderWithDownload(
        jobId = jobId,
        tracks = tracks,
        downloadOf = { queue, files -> rememberCollectionDownload(songIds, queue, files) },
        onResume = onResumeDownload,
    ) { download, quality ->
        ZeroCollectionHeader(
            title = title,
            metadata =
                joinByBullet(
                    pluralStringResource(R.plurals.n_song, songs.size, songs.size),
                    collectionDuration(songs.sumOf { it.song.duration.coerceAtLeast(0) }),
                ),
            covers = remember(songs) { mosaicCovers(songs.map { it.song.thumbnailUrl }) },
            iconRes = iconRes,
            quality = quality,
            onPlay = onPlay.takeIf { hasSongs },
            onShuffle = onShuffle.takeIf { hasSongs },
            download = download.takeIf { hasSongs },
            onDownload = { onDownload(download) },
        )
    }
}
