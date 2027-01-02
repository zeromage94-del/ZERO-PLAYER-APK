package re.muwmix.yuma.ui.player.player_0.sett

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SleepTimerFadeKey
import re.muwmix.yuma.ui.player.player_0.PlayerMenuTitle
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.yumaCombinedClickable
import re.muwmix.yuma.ui.theme.yumaGlassCard
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.ui.theme.zeroShape

@Composable
fun SleepTimerMenuContent(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onBackClick: () -> Unit
) {
    val sleepTimerSecs = state.sleepTimerRemainingSeconds
    val isTimerActive = sleepTimerSecs != null

    var selectedMinutes by remember { mutableIntStateOf(15) }
    var fadeOut by rememberPreference(SleepTimerFadeKey, defaultValue = true)
    val displayMinutes = if (sleepTimerSecs != null) {
        (sleepTimerSecs + 59) / 60
    } else {
        selectedMinutes
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        PlayerMenuTitle(stringResource(R.string.sleep_timer_title))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .yumaCombinedClickable {
                        if (isTimerActive) {
                            onAction(PlayerAction.AdjustSleepTimer(-5))
                        } else {
                            if (selectedMinutes > 5) selectedMinutes -= 5
                        }
                    }
                    .yumaGlassCard(
                        shape = RoundedCornerShape(50),
                        backgroundColor = LocalYumaColors.current.glassBackground,
                        borderColor = LocalYumaColors.current.glassBorder,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("-5", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = MaterialTheme.typography.labelLarge.fontFamily)
            }

            Column(
                modifier = Modifier.width(140.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "$displayMinutes",
                    color = Color.White,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalArchiveTuneFontFamily.current
                )
                Text(
                    text = stringResource(R.string.minutes_unit),
                    color = Color.White.copy(alpha = SettingsDimensions.YumaRowSubtitleAlpha),
                    fontSize = 12.sp,
                    fontFamily = LocalArchiveTuneFontFamily.current
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .yumaCombinedClickable {
                        if (isTimerActive) {
                            onAction(PlayerAction.AdjustSleepTimer(5))
                        } else {
                            if (selectedMinutes < 120) selectedMinutes += 5
                        }
                    }
                    .yumaGlassCard(
                        shape = RoundedCornerShape(50),
                        backgroundColor = LocalYumaColors.current.glassBackground,
                        borderColor = LocalYumaColors.current.glassBorder,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("+5", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = MaterialTheme.typography.labelLarge.fontFamily)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        SettingsSwitchRow(
            title = stringResource(R.string.sleep_timer_fade),
            subtitle = stringResource(R.string.sleep_timer_fade_desc),
            checked = fadeOut,
            onCheckedChange = { fadeOut = it },
        )

        Spacer(modifier = Modifier.height(16.dp))

        val actionColor = if (isTimerActive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .yumaCombinedClickable {
                    if (isTimerActive) {
                        onAction(PlayerAction.StopSleepTimer)
                    } else {
                        onAction(PlayerAction.StartSleepTimer(selectedMinutes))
                    }
                    onBackClick()
                }
                .yumaGlassCard(
                    shape = zeroShape(16.dp),
                    backgroundColor = actionColor,
                    borderColor = Color.Transparent,
                    strokeWidth = SettingsDimensions.GlassBorderThickness,
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isTimerActive) stringResource(R.string.stop_timer) else stringResource(R.string.start_timer),
                color = if (isTimerActive) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = MaterialTheme.typography.labelLarge.fontFamily
            )
        }
    }
}
