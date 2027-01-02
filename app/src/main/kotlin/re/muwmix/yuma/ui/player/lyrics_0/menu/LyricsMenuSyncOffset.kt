package re.muwmix.yuma.ui.player.lyrics_0.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import re.muwmix.yuma.R
import re.muwmix.yuma.lyrics.language.LyricsTranslator
import re.muwmix.yuma.playback.audio.AudioOutputs
import re.muwmix.yuma.ui.player.player_0.PlayerMenuTitle
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.state.LyricsOutput
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily

@Composable
internal fun LyricsMenuSyncOffset(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onBack: () -> Unit
) {
    val font = LocalArchiveTuneFontFamily.current
    // Временное локальное смещение, инициализируемое значением из стейта
    var tempOffset by remember(state.lyricsSyncOffset) { mutableIntStateOf(state.lyricsSyncOffset) }
    var tempOutputOffset by remember(state.lyricsOutput, state.lyricsOutputOffset) {
        mutableIntStateOf(state.lyricsOutputOffset)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        PlayerMenuTitle(stringResource(R.string.sync_offset))

        OffsetSlider(
            label = stringResource(R.string.lyrics_offset_this_song),
            offsetMs = tempOffset,
            accent = MaterialTheme.colorScheme.primary,
            onOffsetChange = { tempOffset = it },
        )

        Spacer(modifier = Modifier.height(20.dp))

        OffsetSlider(
            label = stringResource(R.string.lyrics_offset_this_output, outputName(state.lyricsOutput)),
            offsetMs = tempOutputOffset,
            accent = MaterialTheme.colorScheme.primary,
            onOffsetChange = { tempOutputOffset = it },
        )
        Text(
            text = stringResource(R.string.lyrics_offset_output_hint),
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 12.sp,
            fontFamily = font,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = {
                tempOffset = 0
                tempOutputOffset = 0
            }) {
                Text(stringResource(R.string.action_reset), color = Color.White, fontFamily = MaterialTheme.typography.labelLarge.fontFamily)
            }
            Row {
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_cancel), color = Color.White, fontFamily = MaterialTheme.typography.labelLarge.fontFamily)
                }
                TextButton(onClick = {
                    onAction(PlayerAction.SetLyricsSyncOffset(tempOffset))
                    onAction(PlayerAction.SetLyricsOutputOffset(tempOutputOffset))
                    onBack()
                }) {
                    Text(stringResource(R.string.action_apply), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontFamily = MaterialTheme.typography.labelLarge.fontFamily)
                }
            }
        }
    }
}

@Composable
private fun OffsetSlider(
    label: String,
    offsetMs: Int,
    accent: Color,
    onOffsetChange: (Int) -> Unit,
) {
    val font = LocalArchiveTuneFontFamily.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 14.sp,
                fontFamily = font,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Text(
                text = LyricsTranslator.formatLyricsSyncOffset(offsetMs),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = font,
            )
        }

        Slider(
            value = offsetMs.toFloat(),
            onValueChange = { onOffsetChange(it.roundToInt()) },
            valueRange = -1000f..1000f,
            steps = 79,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
            )
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("-1s", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontFamily = font)
            Text("+1s", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontFamily = font)
        }
    }
}

@Composable
private fun outputName(output: LyricsOutput): String =
    output.name.ifBlank {
        stringResource(
            when (output.kind) {
                AudioOutputs.Kind.PHONE -> R.string.signal_path_device_speaker
                AudioOutputs.Kind.WIRED -> R.string.signal_path_device_wired
                AudioOutputs.Kind.USB -> R.string.signal_path_device_usb
                AudioOutputs.Kind.BLUETOOTH -> R.string.signal_path_device_bluetooth
                AudioOutputs.Kind.HDMI -> R.string.signal_path_device_hdmi
            }
        )
    }
