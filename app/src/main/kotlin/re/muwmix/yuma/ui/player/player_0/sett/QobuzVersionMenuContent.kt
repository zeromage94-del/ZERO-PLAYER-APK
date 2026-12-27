package re.muwmix.yuma.ui.player.player_0.sett

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.isActive
import re.muwmix.yuma.R
import re.muwmix.yuma.flaccore.qbdlx.QbdlxTrack
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.viewmodels.QobuzVersionViewModel

/** "O FLAC não é a música certa": lista o catálogo do Qobuz para o usuário escolher a gravação. */
@Composable
internal fun QobuzVersionMenuContent(
    media: MediaMetadata,
    accent: Color,
    onChosen: () -> Unit,
    viewModel: QobuzVersionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val font = LocalArchiveTuneFontFamily.current

    LaunchedEffect(media.id) { viewModel.open(media) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.qobuz_version_title),
            style = MaterialTheme.typography.titleLarge,
            color = PlayerColors.Text,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        Text(
            text = stringResource(R.string.qobuz_version_hint),
            color = Color.White.copy(alpha = SettingsDimensions.YumaRowSubtitleAlpha),
            fontSize = 12.sp,
            fontFamily = font,
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
        )

        OutlinedTextField(
            value = state.searchText,
            onValueChange = viewModel::onSearchTextChange,
            singleLine = true,
            label = { Text(stringResource(R.string.qobuz_version_search)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        val rows = state.tracks.size + 1
        CompactMenuRow(
            title = stringResource(R.string.qobuz_version_automatic),
            subtitle = stringResource(R.string.qobuz_version_automatic_desc),
            iconResId = R.drawable.auto_awesome,
            isActive = state.pinnedId == null,
            activeIconTint = accent,
            onClick = { viewModel.choose(null, onChosen) },
            index = 0,
            count = rows,
        )

        if (state.loading) {
            CircularProgressIndicator(
                color = accent,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(24.dp),
            )
        } else if (state.tracks.isEmpty()) {
            Text(
                text = stringResource(if (state.failed) R.string.qobuz_version_failed else R.string.qobuz_version_none),
                color = Color.White.copy(alpha = SettingsDimensions.YumaRowSubtitleAlpha),
                fontSize = 14.sp,
                fontFamily = font,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(24.dp),
            )
        } else {
            state.tracks.forEachIndexed { index, track ->
                Spacer(Modifier.height(SettingsDimensions.SegmentedItemGap))
                CompactMenuRow(
                    title = track.fullTitle(),
                    subtitle = track.summary(),
                    iconResId = if (track.id == state.pinnedId) R.drawable.bookmark_filled else R.drawable.music_note,
                    isActive = track.id == state.pinnedId,
                    activeIconTint = accent,
                    onClick = { viewModel.choose(track, onChosen) },
                    index = index + 1,
                    count = rows,
                )
            }
        }
    }
}

internal fun QbdlxTrack.fullTitle(): String =
    version?.takeIf { it.isNotBlank() }?.let { "$title ($it)" } ?: title

/** "Grimes · Art Angels · 3:59 · 24-bit/44,1 kHz" */
internal fun QbdlxTrack.summary(): String =
    listOfNotNull(
        performer?.name?.takeIf { it.isNotBlank() },
        album?.title?.takeIf { it.isNotBlank() },
        duration.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60, it % 60) },
        maximumBitDepth.takeIf { it > 0 }?.let { bits ->
            val rate = if (maximumSamplingRate % 1f == 0f) "${maximumSamplingRate.toInt()}" else "%.1f".format(maximumSamplingRate)
            if (maximumSamplingRate > 0f) "$bits-bit/$rate kHz" else "$bits-bit"
        },
    ).joinToString(" · ")
