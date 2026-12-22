package re.muwmix.yuma.ui.screens.playlist.spotify

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.download.KeptPlaylist
import re.muwmix.yuma.download.shortBadgeLabel

/** Liga ou desliga "manter baixada" para a playlist aberta. */
@Composable
internal fun KeepPlaylistDownloadedRow(
    kept: KeptPlaylist?,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(value = kept != null, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Icon(painterResource(R.drawable.sync), contentDescription = null, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.keep_playlist_downloaded), style = MaterialTheme.typography.bodyLarge)
            Text(
                text =
                    if (kept == null) {
                        stringResource(R.string.keep_playlist_downloaded_desc)
                    } else {
                        stringResource(R.string.keep_playlist_downloaded_on, kept.format.shortBadgeLabel())
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = kept != null, onCheckedChange = null)
    }
}
