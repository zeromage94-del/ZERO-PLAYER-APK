/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.ui.utils.formatFileSize

@Composable
internal fun QobuzFileDetailsDialog(
    item: QobuzDownloadedItem,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.downloads_file_details_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (item.artist.isNotBlank()) {
                    Text(
                        text = listOf(item.artist, item.album).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                FileDetailLine(stringResource(R.string.downloads_file_details_codec), item.codec?.uppercase() ?: item.badge)
                item.sampleRateHz?.let { hz ->
                    val khz = if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(java.util.Locale.US, "%.1f kHz", hz / 1000.0)
                    FileDetailLine(stringResource(R.string.downloads_file_details_sample_rate), khz)
                }
                item.bitsPerSample?.let { bits ->
                    FileDetailLine(stringResource(R.string.downloads_file_details_bit_depth), "$bits-bit")
                }
                item.bitrateBps?.let { bps ->
                    FileDetailLine(stringResource(R.string.downloads_file_details_bitrate), "${bps / 1000} kbps")
                }
                if (item.sizeBytes > 0L) {
                    FileDetailLine(stringResource(R.string.downloads_file_details_size), formatFileSize(item.sizeBytes))
                }
                item.fileUri?.let { uri ->
                    FileDetailLine(stringResource(R.string.downloads_file_details_path), Uri.decode(uri.toString()))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
    )
}

@Composable
private fun FileDetailLine(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

