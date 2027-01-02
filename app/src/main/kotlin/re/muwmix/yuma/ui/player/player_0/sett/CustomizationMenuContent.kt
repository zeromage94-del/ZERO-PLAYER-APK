package re.muwmix.yuma.ui.player.player_0.sett

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.ShowInlineLyricsKey
import re.muwmix.yuma.ui.player.player_0.PlayerMenuTitle
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun CustomizationMenuContent(
    state: PlayerUiState,
    onBackgroundStyleChanged: (Boolean) -> Unit,
    onImmersiveChanged: (Boolean) -> Unit,
    onAction: (PlayerAction) -> Unit
) {
    val count = 6
    val (showInlineLyrics, setShowInlineLyrics) = rememberPreference(ShowInlineLyricsKey, defaultValue = true)

    Column(modifier = Modifier.fillMaxWidth()) {
        PlayerMenuTitle(stringResource(R.string.customization))

        SettingsSwitchRow(
            title = stringResource(R.string.theme),
            subtitle = if (state.isBlurBackgroundEnabled) {
                stringResource(R.string.theme_blur_desc)
            } else {
                stringResource(R.string.theme_gradient_desc)
            },
            checked = state.isBlurBackgroundEnabled,
            onCheckedChange = onBackgroundStyleChanged,
            index = 0,
            count = count,
        )

        Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))

        SettingsSwitchRow(
            title = stringResource(R.string.live_background),
            subtitle = stringResource(R.string.live_background_desc),
            checked = state.isLiveBackgroundEnabled,
            onCheckedChange = { onAction(PlayerAction.ToggleLiveBackground) },
            index = 1,
            count = count,
        )

        Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))

        SettingsSwitchRow(
            title = stringResource(id = R.string.immersive_mode),
            subtitle = if (state.isImmersiveEnabled) {
                stringResource(R.string.theme_immersive_desc)
            } else {
                stringResource(R.string.theme_standard_desc)
            },
            checked = state.isImmersiveEnabled,
            onCheckedChange = onImmersiveChanged,
            index = 2,
            count = count,
        )

        Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))

        SettingsSwitchRow(
            title = stringResource(R.string.codec_info),
            subtitle = stringResource(R.string.codec_info_desc),
            checked = state.showCodecInfo,
            onCheckedChange = { onAction(PlayerAction.ToggleCodecInfo) },
            index = 3,
            count = count,
        )

        Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))

        SettingsSwitchRow(
            title = stringResource(R.string.ambient_glow),
            subtitle = stringResource(R.string.ambient_glow_desc),
            checked = state.isAlbumCoverGlowEnabled,
            onCheckedChange = { onAction(PlayerAction.ToggleAlbumCoverGlow) },
            index = 4,
            count = count,
        )

        Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))

        SettingsSwitchRow(
            title = stringResource(R.string.show_inline_lyrics),
            subtitle = stringResource(R.string.show_inline_lyrics_desc),
            checked = showInlineLyrics,
            onCheckedChange = setShowInlineLyrics,
            index = 5,
            count = count,
        )

        Text(
            text = stringResource(R.string.more_visual_effects_coming_soon),
            color = Color.White.copy(alpha = SettingsDimensions.YumaRowSubtitleAlpha),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp)
        )
    }
}
