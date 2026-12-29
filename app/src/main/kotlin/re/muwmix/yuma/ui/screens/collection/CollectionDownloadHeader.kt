/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.collection

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.ktor.client.request.header
import kotlinx.coroutines.flow.filterNotNull
import re.muwmix.yuma.R
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadSnapshot
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadPanelHost
import re.muwmix.yuma.ui.theme.zeroPillShape

/**
 * Cabeçalho e painel de download num item só da lista: assim o painel aparece sem mudar a conta de itens que
 * vêm antes das músicas, usada por reordenar e pela barra de rolagem.
 *
 * [downloadOf] recebe o pedido em andamento e os arquivos do aparelho e diz o que o botão mostra.
 */
@Composable
internal fun CollectionHeaderWithDownload(
    jobId: String,
    tracks: List<CollectionTrack>,
    downloadOf: @Composable (PlaylistDownloadSnapshot?, CollectionFiles?) -> CollectionDownload,
    onResume: ((PlaylistDownloadFormat) -> Unit)?,
    onSnapshotChange: (PlaylistDownloadSnapshot?) -> Unit = {},
    header: @Composable (CollectionDownload, AudioQuality?) -> Unit,
) {
    val files = rememberCollectionFiles(tracks)
    var queue by remember(jobId) { mutableStateOf<PlaylistDownloadSnapshot?>(null) }
    Column {
        header(downloadOf(queue, files), files.quality)
        PlaylistDownloadPanelHost(
            playlistId = jobId,
            downloadUtil = LocalDownloadUtil.current,
            onResume = onResume,
            onSnapshotChange = {
                queue = it
                onSnapshotChange(it)
            },
        )
    }
}

/** "3 novas para baixar", abaixo das ações. */
@Composable
internal fun NewTracksNotice(
    count: Int,
    onClick: () -> Unit,
) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp), shape = zeroPillShape()) {
        Icon(painterResource(R.drawable.sync), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            text = pluralStringResource(R.plurals.playlist_sync_new_tracks, count, count),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** Capas diferentes das primeiras músicas; quatro viram mosaico no cabeçalho. */
internal fun mosaicCovers(urls: List<String?>): List<String> =
    urls
        .asSequence()
        .filterNotNull()
        .filter(String::isNotBlank)
        .distinct()
        .take(4)
        .toList()
