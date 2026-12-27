/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.collection

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.download.PlaylistDownloadSnapshot
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.audioQualityOf
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalDownloadedTracks
import re.muwmix.yuma.ui.utils.HeaderDownloadState
import re.muwmix.yuma.ui.utils.activeDownloadIds
import re.muwmix.yuma.ui.utils.observeHeaderDownload
import re.muwmix.yuma.ui.utils.sendRemoveDownloads

private const val FLAC_CODEC = "flac"

/** Faixa de uma coleção, só com o que o catálogo de baixadas usa para reconhecê-la no aparelho. */
@Immutable
internal data class CollectionTrack(
    val title: String,
    val artist: String,
    val durationSec: Int?,
    val album: String?,
)

internal fun Song.toCollectionTrack() =
    CollectionTrack(song.title, artists.joinToString { it.name }, song.duration.takeIf { it > 0 }, song.albumName)

internal fun SongItem.toCollectionTrack() =
    CollectionTrack(title, artists.joinToString { it.name }, duration?.takeIf { it > 0 }, album?.name)

internal fun SpotifyTrack.toCollectionTrack() =
    CollectionTrack(name, artists.joinToString { it.name }, (durationMs / 1000).takeIf { it > 0 }, album?.name)

/** O que o botão de baixar mostra. */
@Immutable
sealed interface CollectionDownload {
    data object Available : CollectionDownload

    /** [progress] de 0 a 1, ou nulo enquanto não há número para mostrar. */
    data class Running(val progress: Float?) : CollectionDownload

    /** [isRemovable] só quando tudo veio do YouTube Music: apagar arquivos FLAC é feito em Downloads. */
    data class Done(val isRemovable: Boolean) : CollectionDownload
}

/** Quantas faixas faltam no aparelho e se todas as que existem estão em FLAC. */
@Immutable
internal data class CollectionFiles(
    val missing: Int,
    val isAllFlac: Boolean,
)

internal fun DownloadedTracks.filesOf(tracks: List<CollectionTrack>): CollectionFiles {
    var missing = 0
    var flac = 0
    tracks.forEach { track ->
        val found = findBestByTitleAndArtist(track.title, track.artist, track.durationSec, track.album)
        if (found == null) missing++ else if (found.codec.equals(FLAC_CODEC, ignoreCase = true)) flac++
    }
    return CollectionFiles(missing = missing, isAllFlac = tracks.isNotEmpty() && flac == tracks.size)
}

/**
 * Junta as duas origens de download: [youtube] só conhece o YouTube Music, então uma coleção inteira em
 * FLAC só aparece como baixada por [files]. Baixada pela metade e parada volta a oferecer "Baixar".
 */
internal fun collectionDownload(
    youtube: HeaderDownloadState,
    isYoutubeActive: Boolean,
    queue: PlaylistDownloadSnapshot?,
    files: CollectionFiles?,
): CollectionDownload =
    when {
        queue?.canCancel == true -> CollectionDownload.Running(queue.progressFraction.takeIf { it > 0f })
        youtube is HeaderDownloadState.Completed -> CollectionDownload.Done(isRemovable = true)
        youtube is HeaderDownloadState.Partial && isYoutubeActive ->
            CollectionDownload.Running(youtube.progress.takeIf { it > 0f })
        files?.missing == 0 -> CollectionDownload.Done(isRemovable = false)
        else -> CollectionDownload.Available
    }

/** Coleção do Spotify: as faixas não têm ID próprio de download, então o botão pronto oferece baixar de novo. */
internal fun spotifyCollectionDownload(
    byId: HeaderDownloadState,
    queue: PlaylistDownloadSnapshot?,
    files: CollectionFiles?,
): CollectionDownload {
    val download = collectionDownload(byId, isYoutubeActive = false, queue = queue, files = files)
    return if (download is CollectionDownload.Done) CollectionDownload.Done(isRemovable = false) else download
}

@Composable
internal fun rememberCollectionFiles(tracks: List<CollectionTrack>): CollectionFiles? {
    val catalog by LocalDownloadedTracks.current
    val files by produceState<CollectionFiles?>(null, tracks, catalog) {
        val current = catalog
        value = if (current == null || tracks.isEmpty()) null else withContext(Dispatchers.Default) { current.filesOf(tracks) }
    }
    return files
}

/** O estado do botão de uma coleção cujas faixas têm ID do YouTube Music. */
@Composable
internal fun rememberCollectionDownload(
    songIds: List<String>,
    queue: PlaylistDownloadSnapshot?,
    files: CollectionFiles?,
): CollectionDownload {
    val downloadUtil = LocalDownloadUtil.current
    val youtube by remember(songIds, downloadUtil) {
        downloadUtil
            .observeHeaderDownload(songIds)
            .map { (downloads, state) -> state to activeDownloadIds(songIds, downloads).isNotEmpty() }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = HeaderDownloadState.None to false)
    return collectionDownload(youtube.first, youtube.second, queue, files)
}

/**
 * Toque no botão de baixar de uma coleção com ID do YouTube Music: pede confirmação para apagar o que já está
 * baixado, cancela o que o YouTube Music está baixando ou abre a escolha de formato.
 */
internal fun onCollectionDownloadClick(
    context: Context,
    shown: CollectionDownload,
    songIds: List<String>,
    downloads: Map<String, Download>,
    onConfirmRemove: (List<String>) -> Unit,
    onChooseFormat: () -> Unit,
) {
    val activeIds = activeDownloadIds(songIds, downloads)
    when {
        shown is CollectionDownload.Done && shown.isRemovable -> onConfirmRemove(songIds)
        activeIds.isNotEmpty() -> sendRemoveDownloads(context, activeIds)
        else -> onChooseFormat()
    }
}

/** Selo do cabeçalho: só quando todas as faixas estão mesmo em FLAC no aparelho. */
internal val CollectionFiles?.quality: AudioQuality?
    get() = if (this?.isAllFlac == true) audioQualityOf(FLAC_CODEC) else null
