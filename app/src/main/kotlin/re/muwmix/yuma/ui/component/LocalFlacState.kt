/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkInfo
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.ui.main.LocalDownloadedTracks

/**
 * Whether the FLAC of this song is on the phone. Looks at the file, not at the finished work:
 * deleting a FLAC also ends in a work that succeeded, and the song kept looking downloaded.
 */
@Composable
internal fun rememberHasLocalFlac(
    songId: String,
    title: String,
    artist: String,
    album: String,
    workState: WorkInfo.State?,
    durationSec: Int? = null,
): Boolean {
    val context = LocalContext.current
    val downloadedTracks by LocalDownloadedTracks.current
    val hasLocalFlac by produceState(initialValue = false, songId, workState, downloadedTracks) {
        value =
            FlacDownloader.hasHealthyLocalFile(
                context = context,
                title = title,
                artist = artist,
                album = album,
                songId = songId,
                durationSec = durationSec,
            )
    }
    return hasLocalFlac
}
