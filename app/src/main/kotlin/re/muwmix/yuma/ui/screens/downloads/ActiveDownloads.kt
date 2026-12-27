/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.compose.runtime.Immutable
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.downloads.QobuzFailedItem
import re.muwmix.yuma.downloads.QobuzQueueUiModel
import re.muwmix.yuma.downloads.QobuzQueuedTrack
import re.muwmix.yuma.innertube.YouTube

/** Uma linha de "Baixando agora", de qualquer uma das duas filas. */
@Immutable
internal sealed interface ActiveDownload {
    val key: String

    data class Flac(val track: QobuzQueuedTrack) : ActiveDownload {
        override val key get() = "active_flac:${track.songId}"
    }

    data class FlacFailed(val item: QobuzFailedItem) : ActiveDownload {
        override val key get() = "active_failed:${item.songId}"
    }

    data class YouTube(val entry: DownloadEntryUiModel) : ActiveDownload {
        override val key get() = "active_youtube:${entry.id}"
    }
}

/** As duas filas juntas: primeiro o que baixa agora, depois o que falhou e pede uma escolha, por fim a espera. */
internal fun activeDownloadsOf(
    queue: QobuzQueueUiModel,
    sections: List<DownloadSectionUiModel>,
): List<ActiveDownload> =
    (
        queue.items.map(ActiveDownload::Flac) +
            queue.failedItems.map(ActiveDownload::FlacFailed) +
            sections.flatMap { it.entries }.map(ActiveDownload::YouTube)
    ).distinctBy { it.key }.sortedBy { it.rank() }

private fun ActiveDownload.rank(): Int =
    when (this) {
        is ActiveDownload.Flac -> if (track.isRunning) 0 else 2
        is ActiveDownload.FlacFailed -> 1
        is ActiveDownload.YouTube ->
            when {
                entry.failed -> 1
                entry.paused || entry.downloadState == Download.STATE_QUEUED -> 2
                else -> 0
            }
    }

/** Faixas do YouTube Music que falharam. De um álbum ou playlist, só as que falharam, nunca a coleção inteira. */
internal fun failedSongIdsOf(sections: List<DownloadSectionUiModel>): List<String> =
    sections
        .filter { it.mediaType == DownloadMediaType.SONG }
        .flatMap { section -> section.entries.filter { it.failed }.flatMap { it.songIds } }
        .distinct()
