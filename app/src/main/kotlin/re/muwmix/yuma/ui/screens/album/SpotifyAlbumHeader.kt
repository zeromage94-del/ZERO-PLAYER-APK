/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.screens.collection.CollectionAuthor
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.quality
import re.muwmix.yuma.ui.screens.collection.spotifyCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.ui.utils.HeaderDownloadState
import re.muwmix.yuma.utils.joinByBullet

@Composable
internal fun SpotifyAlbumHeader(
    album: SpotifyAlbum,
    tracks: List<SpotifyTrack>,
    downloadState: HeaderDownloadState,
    jobId: String,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: () -> Unit,
    onResumeDownload: (PlaylistDownloadFormat) -> Unit,
    onArtistClick: (SpotifySimpleArtist) -> Unit,
) {
    val collectionTracks = remember(tracks) { tracks.map { it.toCollectionTrack() } }
    val total = if (album.totalTracks > 0) album.totalTracks else tracks.size
    CollectionHeaderWithDownload(
        jobId = jobId,
        tracks = collectionTracks,
        downloadOf = { queue, files -> spotifyCollectionDownload(downloadState, queue, files) },
        onResume = onResumeDownload,
    ) { download, quality ->
        ZeroCollectionHeader(
            title = album.name,
            metadata =
                joinByBullet(
                    stringResource(R.string.library_entry_album),
                    album.releaseDate?.takeIf(String::isNotBlank)?.let { albumDateLabel(it) },
                    pluralStringResource(R.plurals.n_song, total, total),
                    collectionDuration(tracks.sumOf { it.durationMs / 1000 }),
                ),
            covers = listOfNotNull(SpotifyMapper.getAlbumThumbnail(album)),
            iconRes = R.drawable.album,
            authors = album.artists.map { artist -> CollectionAuthor(artist.name) { onArtistClick(artist) } },
            quality = quality,
            onPlay = onPlay.takeIf { tracks.isNotEmpty() },
            onShuffle = onShuffle.takeIf { tracks.isNotEmpty() },
            download = download.takeIf { tracks.isNotEmpty() },
            onDownload = onDownload,
        )
    }
}

/** `2001-07-30T00:00:00Z` as the reader writes dates; anything else (just the year) stays as it came. */
internal fun albumDateLabel(
    releaseDate: String,
    locale: Locale = Locale.getDefault(),
): String =
    runCatching {
        LocalDate
            .parse(releaseDate.take(10))
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }.getOrDefault(releaseDate)
