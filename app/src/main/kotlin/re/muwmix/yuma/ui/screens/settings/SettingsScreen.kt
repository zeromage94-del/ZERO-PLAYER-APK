/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import re.muwmix.yuma.BuildConfig
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.utils.isPermissionPermanentlyDenied
import re.muwmix.yuma.ui.utils.openAppDetailsSettings
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.ui.theme.TestThemeWrapper
import re.muwmix.yuma.ui.theme.ThemePreviews
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.screens.settings.components.SettingsPermissionBanner
import re.muwmix.yuma.ui.screens.settings.components.SettingsSectionLabel
import re.muwmix.yuma.ui.screens.settings.components.SettingsSegmentedItem
import re.muwmix.yuma.ui.screens.settings.components.SettingsUpdateBanner
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.Updater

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
    var query by rememberSaveable { mutableStateOf("") }

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.settings)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
        scrollable = true,
    ) {
        SettingsSearchField(
            query = query,
            onQueryChange = { query = it },
            modifier =
                Modifier
                    .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                    .padding(bottom = SettingsDimensions.SectionSpacing),
        )
        if (query.isNotBlank()) {
            SettingsSearchResults(query = query, groups = settingsGroups, navController = navController)
            return@YumaSettingsScaffold
        }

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
                    ),
            )

            SettingsItemRows(group.items)
        }
    }
}

/** Telas e opções que batem com a busca; tocar abre a tela onde a opção está. */
@Composable
private fun SettingsSearchResults(
    query: String,
    groups: List<SettingsGroup>,
    navController: NavController,
) {
    val resources = LocalResources.current
    val entries =
        remember(resources) {
            SettingsSearchIndex.flatMap { screen ->
                screen.optionRes.map { option ->
                    SettingsSearchEntry(
                        title = resources.getString(option),
                        screen = resources.getString(screen.titleRes),
                        route = screen.route,
                        iconRes = screen.iconRes,
                    )
                }
            }
        }
    val screens =
        groups.flatMap { it.items }.filter { item ->
            listOf(SettingsSearchEntry(item.title, item.subtitle.orEmpty(), item.key, 0)).matching(query).isNotEmpty()
        }
    val options =
        remember(entries, query) { entries.matching(query) }.map { entry ->
            SettingsItem(
                key = "${entry.route}/${entry.title}",
                icon = painterResource(entry.iconRes),
                title = entry.title,
                subtitle = entry.screen,
                onClick = { navController.navigate(entry.route) },
            )
        }
    val results = screens + options
    if (results.isEmpty()) {
        Text(
            text = stringResource(R.string.no_results_found),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = SettingsDimensions.SectionHeaderHorizontalPadding),
        )
    } else {
        SettingsItemRows(results)
    }
}

@Composable
private fun SettingsItemRows(items: List<SettingsItem>) {
    items.forEachIndexed { index, settingsItem ->
        SettingsSegmentedItem(
            item = settingsItem,
            index = index,
            count = items.size,
            modifier =
                Modifier
                    .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                    .padding(bottom = if (index < items.lastIndex) SettingsDimensions.SegmentedItemGap else 0.dp),
        )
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