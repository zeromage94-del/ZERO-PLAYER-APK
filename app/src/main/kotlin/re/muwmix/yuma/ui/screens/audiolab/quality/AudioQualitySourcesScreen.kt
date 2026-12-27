/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package re.muwmix.yuma.ui.screens.audiolab.quality

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.AudioQualityKey
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.FlacStreamingQualityKey
import re.muwmix.yuma.constants.LosslessProviderOrderKey
import re.muwmix.yuma.constants.MemoryCacheToggleKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.flaccore.community.CommunityStreamResolver
import re.muwmix.yuma.lossless.CommunitySourceState
import re.muwmix.yuma.lossless.QobuzAccount
import re.muwmix.yuma.ui.component.EnumListPreference
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.PreferenceGroupTitle
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.rememberCommunitySourceState
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.utils.rememberQobuzAccount

@Composable
fun AudioQualitySourcesScreen(
    navController: NavController,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val (enableLossless, onEnableLosslessChange) = rememberPreference(EnableLosslessKey, false)
    val (playbackSource, onPlaybackSourceChange) = rememberEnumPreference(PlaybackSourceKey, PlaybackSource.YT_MUSIC)
    val (enableQobuz) = rememberPreference(EnableQobuzKey, true)
    val (providerOrderRaw, onProviderOrderRawChange) = rememberPreference(LosslessProviderOrderKey, "qbdlx,${CommunityStreamResolver.PROVIDER_ID}")
    val (audioQuality, onAudioQualityChange) = rememberEnumPreference(AudioQualityKey, AudioQuality.AUTO)
    val (flacStreamingQuality, onFlacStreamingQualityChange) = rememberEnumPreference(FlacStreamingQualityKey, FlacQuality.CD)
    val (flacDownloadQuality, onFlacDownloadQualityChange) = rememberEnumPreference(FlacDownloadQualityKey, FlacQuality.HI_RES)
    val (memoryCacheToggle, onMemoryCacheToggleChange) = rememberPreference(MemoryCacheToggleKey, false)
    val (downloadLocationUri, _) = rememberPreference(DownloadLocationUriKey, "")
    var activeSheet by remember { mutableStateOf<String?>(null) }

    val folderPickerScope = rememberCoroutineScope()
    // A pasta só é salva depois que o Android concede a permissão persistente e a escrita é confirmada.
    val folderPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        folderPickerScope.launch {
            val ok = re.muwmix.yuma.download.FlacDownloader.safManager(context).persistTreeUri(uri)
            if (!ok) {
                Toast.makeText(context, resources.getString(R.string.folder_persist_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val flacStreaming = playbackSource == PlaybackSource.FLAC
    val losslessEnabled = enableLossless || flacStreaming
    val providerOrder = remember(providerOrderRaw) { normalizeProviderOrder(providerOrderRaw) }
    val flacFolderPath = remember(downloadLocationUri, context) { resolveFolderPath(context, downloadLocationUri) }

    val qobuzAccount = rememberQobuzAccount()
    val communityState = rememberCommunitySourceState()
    val qobuzUi = ProviderItemUi(
        id = "qbdlx",
        name = stringResource(R.string.provider_qobuz),
        status = qobuzStatusText(enableQobuz, qobuzAccount),
        active = losslessEnabled && enableQobuz && qobuzAccount != QobuzAccount.None,
    )
    val communityUi = ProviderItemUi(
        id = CommunityStreamResolver.PROVIDER_ID,
        name = stringResource(R.string.provider_monochrome),
        status = communityStatusText(communityState),
        active = losslessEnabled &&
            (communityState is CommunitySourceState.Active || communityState is CommunitySourceState.OwnServer),
    )
    val ytMusicFallback = ProviderItemUi("yt_music", stringResource(R.string.provider_yt_music), stringResource(R.string.provider_status_yt_fallback), true)

    Box(modifier = Modifier.fillMaxSize()) {
        YumaSettingsScaffold(
            title = { Text(stringResource(R.string.audio_quality_sources_title)) },
            onBackClick = { navController.navigateUp() },
    ) {
        PreferenceGroupTitle(title = stringResource(R.string.stream_priority_section))
        ProviderOrderCard(
            order = providerOrder,
            providerUi = { id ->
                when (id) {
                    "qbdlx" -> qobuzUi
                    CommunityStreamResolver.PROVIDER_ID -> communityUi
                    else -> ProviderItemUi(id, id, "", losslessEnabled)
                }
            },
            fallbackItem = ytMusicFallback,
            onReorder = { updated -> onProviderOrderRawChange(updated.joinToString(",")) },
            onTap = { id -> activeSheet = id },
            modifier = Modifier.padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
        )
        Text(
            text = stringResource(R.string.stream_priority_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = SettingsDimensions.SectionHeaderHorizontalPadding,
                vertical = SettingsDimensions.SectionHeaderBottomPadding,
            ),
        )
        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        PreferenceGroup(title = stringResource(R.string.quality_settings_section)) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.enable_lossless)) },
                    icon = { Icon(painterResource(R.drawable.album), null) },
                    checked = losslessEnabled,
                    onCheckedChange = { enabled ->
                        onEnableLosslessChange(enabled)
                        onPlaybackSourceChange(if (enabled) PlaybackSource.FLAC else PlaybackSource.YT_MUSIC)
                    },
                )
            }
            if (losslessEnabled) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.flac_streaming_toggle)) },
                        description = stringResource(
                            if (flacStreaming) R.string.flac_streaming_on_desc else R.string.flac_streaming_off_desc,
                        ),
                        icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                        checked = flacStreaming,
                        onCheckedChange = { enabled ->
                            // O download em FLAC continua ligado: só muda de onde a música toca.
                            onEnableLosslessChange(true)
                            onPlaybackSourceChange(if (enabled) PlaybackSource.FLAC else PlaybackSource.YT_MUSIC)
                        },
                    )
                }
            }
            item {
                EnumListPreference(
                    title = { Text(stringResource(R.string.audio_quality_streaming)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    selectedValue = audioQuality,
                    onValueSelected = onAudioQualityChange,
                    valueText = { q -> audioQualityLabel(q) },
                )
            }
            if (losslessEnabled) {
                if (flacStreaming) {
                    item {
                        EnumListPreference(
                            title = { Text(stringResource(R.string.flac_streaming_quality)) },
                            icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                            selectedValue = flacStreamingQuality,
                            onValueSelected = onFlacStreamingQualityChange,
                            valueText = { q -> flacQualityLabel(q) },
                        )
                    }
                }
                item {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.flac_download_quality)) },
                        icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                        selectedValue = flacDownloadQuality,
                        onValueSelected = onFlacDownloadQualityChange,
                        valueText = { q -> flacQualityLabel(q) },
                    )
                }
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.memory_cache_toggle)) },
                        icon = { Icon(painterResource(R.drawable.cached), null) },
                        checked = memoryCacheToggle,
                        onCheckedChange = onMemoryCacheToggleChange,
                    )
                }
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.select_flac_download_folder)) },
                        description = flacFolderPath,
                        icon = { Icon(painterResource(R.drawable.snippet_folder), null) },
                        onClick = { folderPickerLauncher.launch(null) },
                    )
                }
            }
        }
        }

        if (activeSheet == "qbdlx") {
            QobuzConfigSheet(onDismiss = { activeSheet = null })
        }
        if (activeSheet == CommunityStreamResolver.PROVIDER_ID) {
            CommunityLosslessConfigSheet(onDismiss = { activeSheet = null })
        }
    }
}
