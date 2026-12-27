package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.DefaultPureSound
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.playback.audio.AudioSignalPathState.OutputDeviceKind
import re.muwmix.yuma.ui.component.quality.ZeroQualityBadge
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.SignalOrigin
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.utils.rememberPreference

/** Formato real, "Som puro" e saída de áudio. Tocar em qualquer ponto abre o caminho do sinal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerSignalLine(
    state: PlayerUiState,
    isVisible: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (pureSound) = rememberPreference(PureSoundKey, defaultValue = DefaultPureSound)
    val signal = state.signal
    val haptics = rememberYumaHaptics()
    // Com fonte grande o que não cabe desce para outra linha; no tamanho normal a linha é uma só.
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                onClickLabel = stringResource(R.string.content_desc_open_signal_path),
                role = Role.Button,
            ) {
                haptics.click()
                onClick()
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
        maxLines = if (isLargeFont) Int.MAX_VALUE else 1,
    ) {
        signal.quality?.let {
            ZeroQualityBadge(quality = it, palette = PlayerColors.Palette, full = true)
        }
        if (signal.origin == SignalOrigin.FLAC_UNAVAILABLE) {
            SignalText(stringResource(R.string.signal_flac_unavailable))
        }
        if (state.isMixing) {
            MixingText(isVisible = isVisible)
        } else if (pureSound && !signal.isProcessed) {
            SignalText(stringResource(R.string.pure_sound))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = when (signal.output) {
                    OutputDeviceKind.USB_DAC -> Icons.Rounded.Usb
                    OutputDeviceKind.WIRED -> Icons.Rounded.Headphones
                    OutputDeviceKind.BLUETOOTH -> Icons.Rounded.Bluetooth
                    OutputDeviceKind.HDMI -> Icons.Rounded.Tv
                    OutputDeviceKind.SPEAKER -> Icons.Rounded.Speaker
                },
                contentDescription = null,
                tint = PlayerColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
            SignalText(
                stringResource(
                    when (signal.output) {
                        OutputDeviceKind.USB_DAC -> R.string.signal_path_device_usb
                        OutputDeviceKind.WIRED -> R.string.signal_path_device_wired
                        OutputDeviceKind.BLUETOOTH -> R.string.signal_path_device_bluetooth
                        OutputDeviceKind.HDMI -> R.string.signal_path_device_hdmi
                        OutputDeviceKind.SPEAKER -> R.string.signal_path_device_speaker
                    },
                ),
            )
        }
        if (signal.origin == SignalOrigin.OFFLINE) {
            SignalText(stringResource(R.string.signal_offline))
        }
    }
}

@Composable
private fun MixingText(isVisible: Boolean) {
    val pulse =
        if (isVisible && !LocalAnimationsDisabled.current) {
            rememberInfiniteTransition(label = "MixingPulse").animateFloat(
                initialValue = 0.45f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "MixingAlpha",
            )
        } else {
            null
        }
    SignalText(
        text = stringResource(R.string.mixing),
        color = PlayerColors.accent,
        modifier = Modifier.graphicsLayer { alpha = pulse?.value ?: 1f },
    )
}

@Composable
private fun SignalText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = PlayerColors.TextSecondary,
) {
    Text(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontFamily = LocalArchiveTuneFontFamily.current,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
        ),
        maxLines = 1,
    )
}

private const val LARGE_FONT_SCALE = 1.5f
