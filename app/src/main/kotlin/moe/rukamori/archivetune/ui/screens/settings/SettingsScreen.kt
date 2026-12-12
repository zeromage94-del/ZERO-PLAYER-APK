/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.navigation.SettingsRoutes
import moe.rukamori.archivetune.ui.utils.isPermissionPermanentlyDenied
import moe.rukamori.archivetune.ui.utils.openAppDetailsSettings
import moe.rukamori.archivetune.ui.state.UpdateState
import moe.rukamori.archivetune.ui.theme.TestThemeWrapper
import moe.rukamori.archivetune.ui.theme.ThemePreviews
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.screens.settings.components.SettingsPermissionBanner
import moe.rukamori.archivetune.ui.screens.settings.components.SettingsSectionLabel
import moe.rukamori.archivetune.ui.screens.settings.components.SettingsSegmentedItem
import moe.rukamori.archivetune.ui.screens.settings.components.SettingsUpdateBanner
import moe.rukamori.archivetune.ui.screens.settings.components.YumaSettingsScaffold
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.utils.Updater

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    updateState: UpdateState,
    onClearUpdateBadge: () -> Unit = {},
) {

    val hasUpdate = updateState is UpdateState.SoftUpdate || updateState is UpdateState.CriticalUpdate

    val latestVersionName = when (updateState) {
        is UpdateState.SoftUpdate -> updateState.versionName
        is UpdateState.CriticalUpdate -> updateState.versionName
        else -> BuildConfig.VERSION_NAME
    }


    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val isAndroid12OrLater = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val storagePermission =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    val notificationPermission =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }

    var isStorageGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, storagePermission) == PackageManager.PERMISSION_GRANTED,
        )
    }

    var isNotificationGranted by remember {
        mutableStateOf(
            notificationPermission == null ||
                ContextCompat.checkSelfPermission(context, notificationPermission) == PackageManager.PERMISSION_GRANTED,
        )
    }

    fun refreshPermissionState() {
        isStorageGranted =
            ContextCompat.checkSelfPermission(context, storagePermission) == PackageManager.PERMISSION_GRANTED
        isNotificationGranted =
            notificationPermission == null ||
            ContextCompat.checkSelfPermission(context, notificationPermission) == PackageManager.PERMISSION_GRANTED
    }

    // Permissions denied after a request whose system dialog will no longer be shown.
    var permanentlyDenied by remember { mutableStateOf(emptySet<String>()) }

    // Re-check when returning from Android's App info screen.
    LifecycleResumeEffect(Unit) {
        refreshPermissionState()
        onPauseOrDispose { }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { result ->
            isStorageGranted = result[storagePermission] == true || isStorageGranted
            if (notificationPermission != null) {
                isNotificationGranted = result[notificationPermission] == true || isNotificationGranted
            }
            permanentlyDenied =
                result
                    .filterValues { granted -> !granted }
                    .keys
                    .filter { context.isPermissionPermanentlyDenied(it) }
                    .toSet()
        }

    val shouldShowPermissionHint = !isStorageGranted || !isNotificationGranted
    var isUpdateDismissed by remember { mutableStateOf(false) }
    val settingsGroups = buildSettingsGroups(navController, isAndroid12OrLater, hasUpdate, context)

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.settings)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
        scrollable = true,
    ) {
        if (hasUpdate && !isUpdateDismissed) {
            SettingsUpdateBanner(
                latestVersion = latestVersionName,
                onClick = {
                    if (BuildConfig.UPDATER_AVAILABLE &&
                        (BuildConfig.DISTRIBUTION == "gms" || BuildConfig.DISTRIBUTION == "foss")
                    ) {
                        navController.navigate(SettingsRoutes.UPDATE)
                    } else {
                        val releaseUrl = Updater.getLatestDownloadUrl().ifBlank {
                            "https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/latest"
                        }
                        try {
                            uriHandler.openUri(releaseUrl)
                        } catch (_: Exception) {
                            if (BuildConfig.UPDATER_AVAILABLE) {
                                navController.navigate(SettingsRoutes.UPDATE)
                            }
                        }
                    }
                },
                onDismiss = { isUpdateDismissed = true },
                modifier =
                    Modifier
                        .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                        .padding(bottom = SettingsDimensions.SectionSpacing),
            )
        }

        if (shouldShowPermissionHint) {
            SettingsPermissionBanner(
                onRequestPermission = {
                    val toRequest =
                        buildList {
                            if (!isStorageGranted) add(storagePermission)
                            if (!isNotificationGranted && notificationPermission != null) {
                                add(notificationPermission)
                            }
                        }
                    if (toRequest.isNotEmpty() && toRequest.all { it in permanentlyDenied }) {
                        // System dialog no longer shows: send the user to App info instead.
                        context.openAppDetailsSettings()
                    } else if (toRequest.isNotEmpty()) {
                        permissionLauncher.launch(toRequest.toTypedArray())
                    }
                },
                modifier =
                    Modifier
                        .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                        .padding(bottom = SettingsDimensions.SectionSpacing),
            )
        }

        settingsGroups.forEachIndexed { groupIndex, group ->
            SettingsSectionLabel(
                text = group.title,
                modifier = Modifier
                    .padding(
                        top = if (groupIndex == 0) 0.dp else SettingsDimensions.SectionSpacing,
                        bottom = SettingsDimensions.SectionHeaderBottomPadding
                    )
                    .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            )

            group.items.forEachIndexed { index, settingsItem ->
                SettingsSegmentedItem(
                    item = settingsItem,
                    index = index,
                    count = group.items.size,
                    modifier =
                        Modifier
                            .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                            .padding(
                                bottom =
                                    if (index < group.items.lastIndex) {
                                        SettingsDimensions.SegmentedItemGap
                                    } else {
                                        0.dp
                                    },
                            ),
                )
            }
        }
    }
}

@ThemePreviews
@Composable
private fun SettingsScreenPreview() {
    TestThemeWrapper {
        SettingsScreen(
            navController = androidx.navigation.compose.rememberNavController(),
            updateState = UpdateState.NoUpdate,
            onClearUpdateBadge = {}
        )
    }
}