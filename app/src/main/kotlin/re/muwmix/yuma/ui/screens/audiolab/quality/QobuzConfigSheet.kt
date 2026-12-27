/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.audiolab.quality

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.QobuzAppIdKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.screens.settings.player.FlacTokenInputs
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.viewmodels.QobuzAccountViewModel

@Composable
internal fun QobuzConfigSheet(
    onDismiss: () -> Unit,
) {
    val (enabled, onEnabledChange) = rememberPreference(EnableQobuzKey, true)
    val (appId, onAppIdChange) = rememberPreference(QobuzAppIdKey, "")
    val (appSecret, onAppSecretChange) = rememberPreference(QobuzAppSecretKey, "")
    val (userAuthToken, onUserAuthTokenChange) = rememberPreference(QobuzUserAuthTokenKey, "")
    val accountViewModel: QobuzAccountViewModel = hiltViewModel()
    val accountState by accountViewModel.uiState.collectAsStateWithLifecycle()
    QualityConfigSheetShell(
        title = stringResource(R.string.qobuz_config_title),
        subtitle = stringResource(R.string.qobuz_config_subtitle),
        onDismiss = onDismiss,
    ) {
        PreferenceGroup(horizontalPadding = 0.dp) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.qobuz_enable)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                )
            }
            FlacTokenInputs(
                qobuzAppId = appId,
                onQobuzAppIdChange = onAppIdChange,
                qobuzAppSecret = appSecret,
                onQobuzAppSecretChange = onAppSecretChange,
                qobuzUserAuthToken = userAuthToken,
                onQobuzUserAuthTokenChange = onUserAuthTokenChange,
            )
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
        PreferenceGroup(title = stringResource(R.string.qobuz_login_title), horizontalPadding = 0.dp) {
            QobuzEmailLoginInputs(
                state = accountState,
                onConnect = accountViewModel::connect,
                onDisconnect = accountViewModel::disconnect,
            )
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
    }
}
