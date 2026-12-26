/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.component.DefaultDialog
import re.muwmix.yuma.ui.theme.YumaSegmentPosition
import re.muwmix.yuma.ui.settings.SettingsAnimations
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.yumaGlassCard

/** Cartão da biblioteca que cria uma playlist a partir de um pedido escrito. */
@Composable
internal fun AiPlaylistCard(
    onConfigureAi: () -> Unit,
    onOpenPlaylist: (playlistId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AiPlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hasAiKey by viewModel.hasAiKey.collectAsStateWithLifecycle()
    var showDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState) {
        val created = (uiState as? AiPlaylistUiState.Created)?.result ?: return@LaunchedEffect
        showDialog = false
        viewModel.reset()
        Toast
            .makeText(
                context,
                resources.getString(R.string.ai_playlist_created, created.name, created.songCount),
                Toast.LENGTH_LONG,
            ).show()
        onOpenPlaylist(created.playlistId)
    }

    if (showDialog) {
        AiPlaylistDialog(
            uiState = uiState,
            onCreate = viewModel::create,
            onDismiss = {
                showDialog = false
                viewModel.reset()
            },
        )
    }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                .yumaClickable(
                    pressedScale = SettingsAnimations.PressScale,
                    onClick = { if (hasAiKey) showDialog = true else onConfigureAi() },
                ).yumaGlassCard(
                    shape = RoundedCornerShape(SettingsDimensions.LibrarySheetRadius),
                    position = YumaSegmentPosition.Single,
                ).padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.auto_awesome),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column {
            Text(
                text = stringResource(R.string.ai_playlist_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(if (hasAiKey) R.string.ai_playlist_desc else R.string.library_top_mixes_configure_ai),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AiPlaylistDialog(
    uiState: AiPlaylistUiState,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var request by rememberSaveable { mutableStateOf("") }
    val progress =
        when (uiState) {
            AiPlaylistUiState.Choosing -> stringResource(R.string.ai_playlist_choosing)
            is AiPlaylistUiState.Searching -> stringResource(R.string.ai_playlist_searching, uiState.searched, uiState.total)
            else -> null
        }

    DefaultDialog(
        onDismiss = onDismiss,
        icon = { Icon(painterResource(R.drawable.auto_awesome), contentDescription = null) },
        title = { Text(stringResource(R.string.ai_playlist_title)) },
        contentScrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
            TextButton(
                enabled = progress == null && request.isNotBlank(),
                onClick = { onCreate(request) },
            ) {
                Text(stringResource(R.string.ai_playlist_action))
            }
        },
    ) {
        OutlinedTextField(
            value = request,
            onValueChange = { request = it },
            enabled = progress == null,
            minLines = 2,
            maxLines = 5,
            placeholder = { Text(stringResource(R.string.ai_playlist_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (progress != null) {
            Row(
                modifier = Modifier.padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(text = progress, style = MaterialTheme.typography.bodyMedium)
            }
        } else if (uiState is AiPlaylistUiState.Failed) {
            Text(
                text = uiState.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}
