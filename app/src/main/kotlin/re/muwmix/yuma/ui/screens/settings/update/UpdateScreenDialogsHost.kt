/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState

@Composable
internal fun UpdateScreenDialogsHost(
    enableNotificationDialog: MutableState<Boolean>,
    onConfirmEnableNotification: () -> Unit,
    nightlyChannelDialog: MutableState<Boolean>,
    onConfirmNightly: () -> Unit,
    dailyNightlyChannelDialog: MutableState<Boolean>,
    onConfirmDailyNightly: () -> Unit,
    showCheckingDialog: Boolean,
    downloadVersion: String?,
    upToDateDialog: MutableState<Boolean>,
    errorDialog: MutableState<Boolean>,
    errorMessage: String?,
) {
    if (enableNotificationDialog.value) {
        EnableUpdateNotificationConfirmDialog(
            onConfirm = { enableNotificationDialog.value = false; onConfirmEnableNotification() },
            onDismiss = { enableNotificationDialog.value = false },
        )
    }
    if (nightlyChannelDialog.value) {
        NightlyChannelConfirmDialog(
            onConfirm = { nightlyChannelDialog.value = false; onConfirmNightly() },
            onDismiss = { nightlyChannelDialog.value = false },
        )
    }
    if (dailyNightlyChannelDialog.value) {
        DailyNightlyChannelConfirmDialog(
            onConfirm = { dailyNightlyChannelDialog.value = false; onConfirmDailyNightly() },
            onDismiss = { dailyNightlyChannelDialog.value = false },
        )
    }
    if (showCheckingDialog) UpdateCheckingDialog()
    if (upToDateDialog.value) {
        UpdateUpToDateDialog(version = downloadVersion, onDismiss = { upToDateDialog.value = false })
    }
    if (errorDialog.value) {
        UpdateErrorDialog(errorMessage = errorMessage, onDismiss = { errorDialog.value = false })
    }
}
