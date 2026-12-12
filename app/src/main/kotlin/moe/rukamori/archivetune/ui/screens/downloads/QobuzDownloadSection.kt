package moe.rukamori.archivetune.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.download.QobuzDownloadedItem
import moe.rukamori.archivetune.downloads.QobuzQueueUiModel
import moe.rukamori.archivetune.ui.main.LocalDatabase
import moe.rukamori.archivetune.ui.screens.settings.components.segmentedSettingsItemShape
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.ui.theme.yumaClickable
import moe.rukamori.archivetune.ui.utils.formatFileSize

private const val CONTENT_TYPE_QOBUZ_HEADER = "qobuz_header"
private const val CONTENT_TYPE_QOBUZ_ENTRY = "qobuz_entry"
private const val CONTENT_TYPE_QOBUZ_QUEUE = "qobuz_queue"

/** Seção "FLAC/MP3 (Qobuz)" da aba Baixados: arquivos reais, com selo de qualidade e remoção. */
internal fun LazyListScope.qobuzDownloadSection(
    items: List<QobuzDownloadedItem>,
    onPlay: (QobuzDownloadedItem) -> Unit,
    onRemoveAll: () -> Unit,
    onRemove: (QobuzDownloadedItem) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "qobuz_header", contentType = CONTENT_TYPE_QOBUZ_HEADER) {
        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FLAC/MP3 (Qobuz)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${items.size} faixas · ${formatFileSize(items.sumOf { it.sizeBytes })}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            YdsHeaderActionButton(
                icon = R.drawable.delete,
                contentDescription = "Remover todos os downloads do Qobuz",
                onClick = onRemoveAll,
            )
        }
    }
    item(key = "qobuz_header_gap") { Spacer(Modifier.height(6.dp)) }
    itemsIndexed(
        items = items,
        key = { _, item -> "qobuz:${item.songId}" },
        contentType = { _, _ -> CONTENT_TYPE_QOBUZ_ENTRY },
    ) { index, item ->
        Surface(
            shape = segmentedSettingsItemShape(index, items.size),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).yumaClickable { onPlay(item) },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOf(item.artist, item.album).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CodecBadge(item.badge)
                Text(
                    text = formatFileSize(item.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                YdsHeaderActionButton(
                    icon = R.drawable.delete,
                    contentDescription = "Remover download",
                    onClick = { onRemove(item) },
                )
            }
        }
    }
    item(key = "qobuz_spacer") { Spacer(Modifier.height(SettingsDimensions.SectionSpacing)) }
}

/** Fila do Qobuz na aba "Em andamento": quantas faixas faltam, progresso das que estão baixando e cancelar. */
internal fun LazyListScope.qobuzQueueItem(
    queue: QobuzQueueUiModel,
    onCancel: () -> Unit,
) {
    if (queue.count == 0) return
    item(key = "qobuz_queue", contentType = CONTENT_TYPE_QOBUZ_QUEUE) {
        Surface(
            shape = segmentedSettingsItemShape(0, 1),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "FLAC/MP3 (Qobuz)", style = MaterialTheme.typography.bodyLarge)
                    val songs = pluralStringResource(R.plurals.n_song, queue.count, queue.count)
                    val speed = stringResource(R.string.download_speed, formatFileSize(queue.speedBytesPerSecond))
                    Text(
                        text = if (queue.progress != null) "$songs · $speed" else songs,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    queue.progress?.let { progress ->
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
                YdsHeaderActionButton(
                    icon = R.drawable.close,
                    contentDescription = stringResource(android.R.string.cancel),
                    onClick = onCancel,
                )
            }
        }
    }
    item(key = "qobuz_queue_gap") { Spacer(Modifier.height(6.dp)) }
}

/** Selo de codec/qualidade: FLAC 24-bit, FLAC 16-bit, MP3 320, OPUS ou AAC. */
@Composable
internal fun CodecBadge(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Selo OPUS/AAC de um download do YouTube Music, a partir do formato salvo no banco. */
@Composable
internal fun YoutubeCodecBadge(songId: String, modifier: Modifier = Modifier) {
    val database = LocalDatabase.current
    val format by remember(songId) { database.format(songId) }.collectAsState(initial = null)
    val label = youtubeCodecLabel(format?.mimeType, format?.codecs) ?: return
    CodecBadge(label, modifier)
}

internal fun youtubeCodecLabel(mimeType: String?, codecs: String?): String? {
    val all = "${mimeType.orEmpty()} ${codecs.orEmpty()}".lowercase()
    return when {
        "opus" in all || "webm" in all -> "OPUS"
        "mp4a" in all || "aac" in all || "audio/mp4" in all -> "AAC"
        else -> null
    }
}
