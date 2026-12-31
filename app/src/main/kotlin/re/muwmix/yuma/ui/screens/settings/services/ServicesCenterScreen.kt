package re.muwmix.yuma.ui.screens.settings.services

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.PreferenceGroupTitle
import re.muwmix.yuma.ui.component.ServiceTone
import re.muwmix.yuma.ui.component.ZeroServiceCard
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.screens.audiolab.quality.CommunityLosslessConfigSheet
import re.muwmix.yuma.ui.screens.audiolab.quality.QobuzConfigSheet
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.SpotifyLinks
import re.muwmix.yuma.utils.rememberFlacEnabled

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
    var openSheet by rememberSaveable { mutableStateOf<FlacSheet?>(null) }
    val openAccount = { navController.navigate(SettingsRoutes.ACCOUNT) }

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

        ServiceSection(R.string.services_section_accounts) {
            ZeroServiceCard(
                name = stringResource(R.string.provider_yt_music),
                purpose = stringResource(R.string.service_youtube_purpose),
                status = accountStatusText(snapshot.youtubeConnected, snapshot.youtubeAccount),
                tone = if (snapshot.youtubeConnected) ServiceTone.Ready else ServiceTone.Off,
                actionLabel = accountActionLabel(snapshot.youtubeConnected),
                onAction = openAccount,
                onClick = openAccount,
            )
            ZeroServiceCard(
                name = stringResource(R.string.service_spotify),
                purpose = stringResource(R.string.service_spotify_purpose),
                status = accountStatusText(snapshot.spotifyConnected, snapshot.spotifyAccount),
                tone = if (snapshot.spotifyConnected) ServiceTone.Ready else ServiceTone.Off,
                actionLabel = accountActionLabel(snapshot.spotifyConnected),
                onAction = openAccount,
                onClick = openAccount,
            )
        }

        ServiceSection(R.string.services_section_flac) {
            QobuzServiceCard(
                isEnabled = snapshot.qobuzEnabled,
                account = snapshot.qobuzAccount,
                check = qobuzCheck,
                onTest = viewModel::validateQobuz,
                onOpen = { openSheet = FlacSheet.Qobuz },
            )
            MonochromeServiceCard(onOpen = { openSheet = FlacSheet.Monochrome })
            PreferenceEntry(
                title = { Text(stringResource(R.string.audio_quality_sources_title)) },
                description = stringResource(
                    if (rememberFlacEnabled()) R.string.services_flac_order_hint else R.string.services_flac_off_hint,
                ),
                icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_QUALITY) },
                showChevron = true,
            )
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

    }

    when (openSheet) {
        FlacSheet.Qobuz -> QobuzConfigSheet(onDismiss = { openSheet = null })
        FlacSheet.Monochrome -> CommunityLosslessConfigSheet(onDismiss = { openSheet = null })
        null -> Unit
    }
}

private enum class FlacSheet { Qobuz, Monochrome }

@Composable
private fun ServiceSection(
    @StringRes titleRes: Int,
    content: @Composable () -> Unit,
) {
    PreferenceGroupTitle(title = stringResource(titleRes))
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
    ) {
        content()
    }
    Spacer(Modifier.height(SettingsDimensions.SectionSpacing))
}

@Composable
private fun accountStatusText(isConnected: Boolean, account: String?): String = when {
    !isConnected -> stringResource(R.string.service_not_connected)
    account == null -> stringResource(R.string.service_connected)
    else -> stringResource(R.string.service_connected_as, account)
}

@Composable
private fun accountActionLabel(isConnected: Boolean): String =
    stringResource(if (isConnected) R.string.service_action_manage else R.string.service_action_connect)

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
                placeholder = { Text(stringResource(R.string.spotify_transfer_link_placeholder)) },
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
