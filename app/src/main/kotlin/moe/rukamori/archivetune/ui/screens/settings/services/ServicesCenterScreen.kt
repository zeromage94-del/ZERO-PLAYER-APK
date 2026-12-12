package moe.rukamori.archivetune.ui.screens.settings.services

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import moe.rukamori.archivetune.utils.SpotifyLinks
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.navigation.SettingsRoutes
import moe.rukamori.archivetune.ui.screens.settings.components.YumaSettingsScaffold
import moe.rukamori.archivetune.ui.settings.SettingsDimensions

/**
 * Central de serviços: um lugar só para ver e configurar as contas que o app usa de verdade
 * (YouTube Music, Spotify e Qobuz). Mostra o estado real; nenhum token aparece na tela.
 */
@Composable
fun ServicesCenterScreen(
    navController: NavController,
    viewModel: ServicesCenterViewModel = hiltViewModel(),
) {
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val qobuzCheck by viewModel.qobuzCheck.collectAsStateWithLifecycle()
    var showImport by remember { mutableStateOf(false) }

    if (showImport) {
        ImportPlaylistDialog(
            onDismiss = { showImport = false },
            onOpen = { route ->
                showImport = false
                navController.navigate(route)
            },
        )
    }

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.services_center_title)) },
        onBackClick = { navController.navigateUp() },
    ) {
        Text(
            text = stringResource(R.string.services_center_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = SettingsDimensions.SectionHeaderHorizontalPadding,
                vertical = SettingsDimensions.SectionHeaderBottomPadding,
            ),
        )

        PreferenceGroup(title = stringResource(R.string.import_playlist_title)) {
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.import_playlist_by_link)) },
                    description = stringResource(R.string.import_playlist_hint),
                    icon = { Icon(painterResource(R.drawable.download), null) },
                    onClick = { showImport = true },
                    showChevron = true,
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        PreferenceGroup(title = stringResource(R.string.provider_yt_music)) {
            item {
                PreferenceEntry(
                    title = {
                        Text(
                            stringResource(
                                if (snapshot.youtubeConnected) R.string.service_connected else R.string.service_not_connected,
                            ),
                        )
                    },
                    description = snapshot.youtubeAccount
                        ?: stringResource(R.string.service_youtube_hint),
                    icon = { Icon(painterResource(R.drawable.account), null) },
                    onClick = { navController.navigate(SettingsRoutes.ACCOUNT) },
                    showChevron = true,
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        PreferenceGroup(title = stringResource(R.string.service_spotify)) {
            item {
                PreferenceEntry(
                    title = {
                        Text(
                            stringResource(
                                if (snapshot.spotifyConnected) R.string.service_connected else R.string.service_not_connected,
                            ),
                        )
                    },
                    description = snapshot.spotifyAccount ?: stringResource(R.string.service_spotify_hint),
                    icon = { Icon(painterResource(R.drawable.music_note), null) },
                    onClick = { navController.navigate(SettingsRoutes.ACCOUNT) },
                    showChevron = true,
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        PreferenceGroup(title = stringResource(R.string.provider_qobuz)) {
            item {
                PreferenceEntry(
                    title = {
                        Text(
                            stringResource(
                                when {
                                    !snapshot.qobuzEnabled -> R.string.service_disabled
                                    snapshot.qobuzConfigured -> R.string.service_configured
                                    else -> R.string.service_not_configured
                                },
                            ),
                        )
                    },
                    description = qobuzMissingText(snapshot),
                    icon = { Icon(painterResource(R.drawable.lock), null) },
                    onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_QUALITY) },
                    showChevron = true,
                )
            }
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.service_validate)) },
                    description = qobuzCheckText(qobuzCheck),
                    icon = { Icon(painterResource(R.drawable.sync), null) },
                    trailingContent = {
                        if (qobuzCheck == QobuzCheck.Checking) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    },
                    onClick = viewModel::validateQobuz,
                    isEnabled = snapshot.qobuzHasToken && qobuzCheck != QobuzCheck.Checking,
                )
            }
        }
        Text(
            text = stringResource(R.string.service_qobuz_permissions),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = SettingsDimensions.SectionHeaderHorizontalPadding,
                vertical = SettingsDimensions.SectionHeaderBottomPadding,
            ),
        )
        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))
    }
}

private val YoutubePlaylistId = Regex("[?&]list=([A-Za-z0-9_-]+)")

/** Rota da tela da playlist para um link colado (Spotify: playlist/álbum; YouTube: playlist). */
internal fun importRouteFor(text: String): String? =
    SpotifyLinks.find(text)?.route
        ?: YoutubePlaylistId.find(text)?.groupValues?.get(1)?.let { "online_playlist/$it" }

@Composable
private fun ImportPlaylistDialog(
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val context = LocalContext.current
    var link by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_playlist_by_link)) },
        text = {
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                singleLine = true,
                placeholder = { Text("https://open.spotify.com/playlist/…") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val route = importRouteFor(link)
                    if (route == null) {
                        Toast.makeText(context, R.string.import_playlist_invalid, Toast.LENGTH_SHORT).show()
                    } else {
                        onOpen(route)
                    }
                },
            ) { Text(stringResource(R.string.import_playlist_open)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun qobuzMissingText(s: ServicesSnapshot): String {
    if (s.qobuzConfigured) return stringResource(R.string.service_qobuz_ready, s.qobuzSecretCount)
    val missing = buildList {
        if (!s.qobuzHasAppId) add(stringResource(R.string.qobuz_app_id))
        if (!s.qobuzHasAppSecret) add(stringResource(R.string.qobuz_app_secret))
        if (!s.qobuzHasToken) add(stringResource(R.string.qobuz_user_auth_token))
    }
    return stringResource(R.string.service_missing_fields, missing.joinToString(", "))
}

@Composable
private fun qobuzCheckText(check: QobuzCheck): String = when (check) {
    QobuzCheck.Idle -> stringResource(R.string.service_validate_hint)
    QobuzCheck.Checking -> stringResource(R.string.service_checking)
    QobuzCheck.Rejected -> stringResource(R.string.service_qobuz_rejected)
    is QobuzCheck.Failed -> stringResource(R.string.service_check_failed, check.reason)
    is QobuzCheck.Valid -> {
        val info = check.info
        val quality = stringResource(
            when {
                info.hiRes -> R.string.service_qobuz_quality_hires
                info.lossless -> R.string.service_qobuz_quality_lossless
                else -> R.string.service_qobuz_quality_lossy
            },
        )
        val signing = when (check.signingOk) {
            true -> stringResource(R.string.service_qobuz_signing_ok)
            false -> stringResource(R.string.service_qobuz_signing_bad)
            null -> null
        }
        listOfNotNull(
            info.name.takeIf { it.isNotBlank() },
            info.plan?.takeIf { it.isNotBlank() },
            info.country?.takeIf { it.isNotBlank() },
            quality,
            signing,
        ).joinToString(" · ")
    }
}
