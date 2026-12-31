/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package re.muwmix.yuma.ui.screens.audiolab

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.audiodsp.AudioLabEqPresets
import re.muwmix.yuma.audiodsp.AudioLabSoundProfiles
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.AudioQualityKey
import re.muwmix.yuma.constants.AutomixEnabledKey
import re.muwmix.yuma.constants.CrossfadeDurationKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.DefaultHiResOutput
import re.muwmix.yuma.constants.DeviceAudioProfilesKey
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.HiResOutputKey
import re.muwmix.yuma.constants.LosslessProviderOrderKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey
import re.muwmix.yuma.flaccore.community.CommunityStreamResolver
import re.muwmix.yuma.lossless.CommunitySourceState
import re.muwmix.yuma.lossless.QobuzAccount
import re.muwmix.yuma.playback.audio.AudioOutputs
import re.muwmix.yuma.playback.audio.AudioSignalPathState
import re.muwmix.yuma.playback.audio.DeviceAudioProfileMap
import re.muwmix.yuma.playback.audio.DeviceAudioProfileMode
import re.muwmix.yuma.ui.component.ActionPromptDialog
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.screens.audiolab.quality.normalizeProviderOrder
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.groupTitle
import re.muwmix.yuma.ui.theme.zeroPillShape
import re.muwmix.yuma.utils.rememberCommunitySourceState
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.utils.rememberQobuzAccount
import re.muwmix.yuma.viewmodels.AudioLabViewModel
import re.muwmix.yuma.ui.theme.zeroShape

@Composable
fun AudioLabScreen(
    navController: NavController,
    viewModel: AudioLabViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bypassed by viewModel.bypassed.collectAsStateWithLifecycle()
    val playerConnection = LocalPlayerConnection.current
    val isPlaying = playerConnection?.isPlaying?.collectAsStateWithLifecycle()?.value ?: false
    var showResetDialog by remember { mutableStateOf(false) }

    val (audioQuality) = rememberEnumPreference(AudioQualityKey, defaultValue = AudioQuality.AUTO)
    val (enableLossless) = rememberPreference(EnableLosslessKey, defaultValue = false)
    val (playbackSource) = rememberEnumPreference(PlaybackSourceKey, defaultValue = PlaybackSource.YT_MUSIC)
    val (providerOrderRaw) = rememberPreference(LosslessProviderOrderKey, defaultValue = "qbdlx")
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val signalPath by remember(playerConnection) {
        playerConnection?.service?.audioSignalPath ?: MutableStateFlow(AudioSignalPathState())
    }.collectAsStateWithLifecycle(AudioSignalPathState())
    val (audioNormalization, onAudioNormalizationChange) = rememberPreference(AudioNormalizationKey, defaultValue = false)
    val (crossfadeEnabled, onCrossfadeEnabledChange) = rememberPreference(CrossfadeEnabledKey, defaultValue = false)
    val (crossfadeDurationSeconds) = rememberPreference(CrossfadeDurationKey, defaultValue = 5f)
    val (automixEnabled, onAutomixEnabledChange) = rememberPreference(AutomixEnabledKey, defaultValue = false)
    val (transitionMode, onTransitionModeChange) = rememberEnumPreference(TransitionModeKey, defaultValue = TransitionMode.OFF)
    val (hiResOutput, onHiResOutputChange) = rememberPreference(HiResOutputKey, defaultValue = DefaultHiResOutput)
    val (deviceProfilesRaw, onDeviceProfilesRawChange) = rememberPreference(DeviceAudioProfilesKey, defaultValue = "")
    val deviceProfiles = remember(deviceProfilesRaw) { DeviceAudioProfileMap.parse(deviceProfilesRaw) }
    // O perfil por dispositivo (PURE_AUDIO) é aplicado pelo MusicService ao trocar de saída,
    // com esta tela aberta ou não (MusicService.observeDeviceAudioProfiles).

    val outputs = playerConnection?.service?.audioOutputs
    val realDevices by remember(outputs) { outputs?.devices ?: MutableStateFlow(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val realMixer by remember(outputs) { outputs?.mixer ?: MutableStateFlow(null) }.collectAsStateWithLifecycle(null)
    val bluetoothWatcher = remember { re.muwmix.yuma.playback.audio.BluetoothCodecWatcher(context) }
    DisposableEffect(bluetoothWatcher) {
        bluetoothWatcher.start()
        onDispose { bluetoothWatcher.stop() }
    }
    val bluetoothState by bluetoothWatcher.state.collectAsStateWithLifecycle()

    ListenToAudioTap(active = isPlaying)

    if (showResetDialog) {
        ActionPromptDialog(
            title = stringResource(R.string.audio_lab_reset_all),
            onDismiss = { showResetDialog = false },
            onCancel = { showResetDialog = false },
            onConfirm = {
                showResetDialog = false
                viewModel.resetAllFx()
            },
        ) {
            Text(
                text = stringResource(R.string.audio_lab_reset_all_confirm),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val activeFxCount = remember(state.spatial.enabled, state.reverb.enabled, state.loudness.enabled, state.eightD.enabled) {
        listOf(state.spatial.enabled, state.reverb.enabled, state.loudness.enabled, state.eightD.enabled).count { it }
    }

    val activeProfileId = remember(state, bypassed) {
        if (bypassed) null else AudioLabSoundProfiles.matchingProfileId(state)
    }

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.audio_lab_title)) },
        onBackClick = { navController.navigateUp() },
        actions = {
            IconButton(onClick = { showResetDialog = true }) {
                Icon(
                    painter = painterResource(R.drawable.replay),
                    contentDescription = stringResource(R.string.audio_lab_reset_all),
                )
            }
        },
    ) {
        AudioLabSpectrumHero(
            state = state,
            bypassed = bypassed,
            isPlaying = isPlaying,
            onToggleBypass = viewModel::toggleBypass,
            onNavigateEq = { navController.navigate(SettingsRoutes.AUDIO_LAB_EQUALIZER) },
            onNavigateFx = { navController.navigate(SettingsRoutes.AUDIO_LAB_FX) },
            modifier = Modifier.padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
        )

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        val isPureAudioActive =
            !state.eq.enabled &&
                activeFxCount == 0 &&
                hiResOutput &&
                !audioNormalization &&
                !crossfadeEnabled &&
                !automixEnabled &&
                transitionMode == TransitionMode.OFF

        val routeSnapshot = remember(signalPath, isPureAudioActive, isPlaying, realDevices, realMixer, bluetoothState) {
            val sr = signalPath.decoder.sampleRateHz.takeIf { it > 0 } ?: signalPath.source.sampleRateHz
            // Profundidade do arquivo (16/24-bit), não a do formato interno do decodificador (float 32-bit).
            val bits = signalPath.source.bitsPerSample.takeIf { it > 0 } ?: signalPath.decoder.bitDepth
            val outRate = signalPath.output.sampleRateHz.takeIf { it > 0 }
            val outName = signalPath.output.deviceName.ifBlank { signalPath.output.deviceKind.name }
            // Mapeamento pelo enum (nunca por .name: "USB_DAC" != "USB" fazia todo DAC virar alto-falante).
            val outKind = outputKindOf(signalPath.output.deviceKind)
            // Saída real do AudioOutputs; o snapshot sintético só é usado se o serviço ainda não publicou dispositivos.
            val activeDevice = realDevices.firstOrNull { it.isActive }
                ?: re.muwmix.yuma.playback.audio.AudioOutputs.Device(
                    id = 0,
                    type = 0,
                    name = outName,
                    kind = outKind,
                    isActive = true,
                    isChosen = false,
                    maxSampleRate = outRate,
                )
            if (sr > 0) {
                re.muwmix.yuma.playback.audio.AudioRouteDiagnostics.buildSnapshot(
                    sourceMime = signalPath.source.codec.ifBlank { if (signalPath.source.isLossless) "audio/flac" else "audio/pcm" },
                    sourceSampleRateHz = sr,
                    sourceBitDepth = bits.takeIf { it > 0 },
                    dspActive = signalPath.dsp.activeProcessors.isNotEmpty() || !isPureAudioActive,
                    activeDevice = activeDevice,
                    mixer = realMixer,
                    bluetoothState = bluetoothState,
                    systemMixerRateHz = outRate ?: 48_000,
                    labels = re.muwmix.yuma.playback.audio.AudioRouteLabels.from(context),
                )
            } else {
                null
            }
        }

        val diagSummary = remember(routeSnapshot) {
            routeSnapshot?.let { snap ->
                "${snap.sourceLabel} → ${snap.processingLabel} → ${snap.outputLabel}"
            }.orEmpty()
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            shape = zeroShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.pure_audio_card_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (isPureAudioActive) {
                        Text(
                            text = stringResource(R.string.pure_audio_active_badge),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(
                    text = diagSummary.ifBlank { stringResource(R.string.pure_audio_idle_summary) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                routeSnapshot?.resampleWarning?.let { warning ->
                    Text(
                        text = warning,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Button(
                    onClick = {
                        val service = playerConnection?.service
                        if (service != null) {
                            service.setPureSound(true)
                        } else {
                            viewModel.resetAllFx()
                            onHiResOutputChange(true)
                            onAudioNormalizationChange(false)
                            onCrossfadeEnabledChange(false)
                            onAutomixEnabledChange(false)
                            onTransitionModeChange(TransitionMode.OFF)
                        }
                        Toast.makeText(
                            context,
                            resources.getString(R.string.pure_audio_applied_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    enabled = !isPureAudioActive,
                    modifier = Modifier.fillMaxWidth(),
                    shape = zeroPillShape(),
                ) {
                    Text(
                        text = if (isPureAudioActive) {
                            stringResource(R.string.pure_audio_active_badge)
                        } else {
                            stringResource(R.string.pure_audio_button)
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            shape = zeroShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.device_profiles_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.device_profiles_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val deviceTargets = listOf(
                    AudioSignalPathState.OutputDeviceKind.USB_DAC to stringResource(R.string.signal_path_device_usb),
                    AudioSignalPathState.OutputDeviceKind.BLUETOOTH to stringResource(R.string.signal_path_device_bluetooth),
                    AudioSignalPathState.OutputDeviceKind.WIRED to stringResource(R.string.signal_path_device_wired),
                    AudioSignalPathState.OutputDeviceKind.SPEAKER to stringResource(R.string.signal_path_device_speaker),
                )
                deviceTargets.forEach { (kind, label) ->
                    val currentMode = deviceProfiles.modeFor(kind)
                    val isPure = currentMode == DeviceAudioProfileMode.PURE_AUDIO
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (signalPath.output.deviceKind == kind) "$label •" else label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (signalPath.output.deviceKind == kind) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = isPure,
                                onClick = {
                                    onDeviceProfilesRawChange(
                                        deviceProfiles.withMode(kind, DeviceAudioProfileMode.PURE_AUDIO).serialize(),
                                    )
                                },
                                label = { Text(stringResource(R.string.device_profile_pure)) },
                            )
                            FilterChip(
                                selected = !isPure,
                                onClick = {
                                    onDeviceProfilesRawChange(
                                        deviceProfiles.withMode(kind, DeviceAudioProfileMode.CUSTOM_FX).serialize(),
                                    )
                                },
                                label = { Text(stringResource(R.string.device_profile_custom)) },
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        AudioLabSoundProfilesRow(
            activeProfileId = activeProfileId,
            bypassed = bypassed,
            onSelectProfile = viewModel::applySoundProfile,
        )

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        val autoEqContext = androidx.compose.ui.platform.LocalContext.current
val autoEqResources = androidx.compose.ui.platform.LocalResources.current
        val autoEqScope = androidx.compose.runtime.rememberCoroutineScope()
        val autoEqImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            autoEqScope.launch {
                // Leitura fora da main thread e limitada: um arquivo errado/gigante não trava a UI.
                val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val text = runCatching {
                        autoEqContext.contentResolver.openInputStream(uri)?.use { input ->
                            val bytes = input.readNBytesCompat(AutoEqMaxBytes + 1)
                            if (bytes.size > AutoEqMaxBytes) null else String(bytes, Charsets.UTF_8)
                        }
                    }.getOrNull()
                    text?.let { re.muwmix.yuma.playback.audio.AutoEqParser.parseParametricText(it) }
                }
                if (parsed != null) {
                    viewModel.applyAutoEq(parsed)
                    android.widget.Toast.makeText(
                        autoEqContext,
                        autoEqResources.getString(R.string.autoeq_applied, parsed.bandGainsDb.size, parsed.preampDb.toString()),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    android.widget.Toast.makeText(
                        autoEqContext,
                        autoEqResources.getString(R.string.autoeq_invalid_file),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            shape = zeroShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.autoeq_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    androidx.compose.material3.TextButton(
                        onClick = { autoEqImportLauncher.launch(arrayOf("text/plain", "*/*")) },
                    ) {
                        Text(stringResource(R.string.autoeq_import))
                    }
                }
                var showAutoEqSearch by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                var autoEqInitialQuery by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
                androidx.compose.material3.FilledTonalButton(
                    onClick = {
                        autoEqInitialQuery = outputs?.devices?.value?.firstOrNull { it.isActive }?.name.orEmpty()
                        showAutoEqSearch = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.autoeq_search_title))
                }
                if (showAutoEqSearch) {
                    AutoEqSearchSheet(
                        viewModel = viewModel,
                        initialQuery = autoEqInitialQuery,
                        onDismiss = { showAutoEqSearch = false },
                    )
                }
                Text(
                    text = stringResource(R.string.autoeq_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    re.muwmix.yuma.playback.audio.AutoEqParser.builtInProfiles.forEach { profile ->
                        val selected = state.eq.enabled && !bypassed && state.eq.presetId == profile.id
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.applyAutoEq(profile) },
                            label = { Text(profile.name) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
            ) {
                val eqPresetName = AudioLabEqPresets.byId(state.eq.presetId)?.name ?: stringResource(R.string.custom)
                SummarySketchCard(
                    title = stringResource(R.string.audio_lab_eq_title),
                    subtitle = if (state.eq.enabled) eqPresetName else stringResource(R.string.disabled),
                    active = state.eq.enabled,
                    onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_EQUALIZER) },
                    modifier = Modifier.weight(1f),
                    sketch = {
                        EqualizerSketch(
                            eq = state.eq,
                            isPlaying = isPlaying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                        )
                    },
                )

                val fxNames = listOfNotNull(
                    if (state.reverb.enabled) stringResource(R.string.audio_lab_reverb_title) else null,
                    if (state.eightD.enabled) stringResource(R.string.audio_lab_eight_d_title) else null,
                    if (state.loudness.enabled) stringResource(R.string.audio_lab_loudness_title) else null,
                    if (state.spatial.enabled) stringResource(R.string.audio_lab_spatial_title) else null,
                )
                SummarySketchCard(
                    title = stringResource(R.string.audio_lab_fx_title),
                    subtitle = if (fxNames.isNotEmpty()) {
                        "${fxNames.size} · ${fxNames.joinToString(", ")}"
                    } else {
                        stringResource(R.string.disabled)
                    },
                    active = activeFxCount > 0,
                    onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_FX) },
                    modifier = Modifier.weight(1f),
                    sketch = {
                        FxSketch(
                            activeCount = activeFxCount,
                            isPlaying = isPlaying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                        )
                    },
                )
            }
        }

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        val losslessEnabled = enableLossless || playbackSource == PlaybackSource.FLAC
        val qobuzReady = rememberQobuzAccount() != QobuzAccount.None
        val isCommunityOn = rememberCommunitySourceState() != CommunitySourceState.Off
        val monochromeLabel = stringResource(R.string.provider_monochrome)
        val qobuzLabel = stringResource(R.string.provider_qobuz)
        val ytMusicLabel = stringResource(R.string.provider_yt_music)
        val activeLosslessProviders = normalizeProviderOrder(providerOrderRaw)
            .mapNotNull { id ->
                when (id) {
                    "qbdlx" -> if (qobuzReady) qobuzLabel else null
                    CommunityStreamResolver.PROVIDER_ID -> if (isCommunityOn) monochromeLabel else null
                    else -> null
                }
            }
            .distinct()
        val qualityDescription = if (losslessEnabled && playbackSource != PlaybackSource.FLAC) {
            stringResource(R.string.flac_download_only_summary)
        } else if (losslessEnabled) {
            val sourcesSummary = if (activeLosslessProviders.isNotEmpty()) {
                activeLosslessProviders.joinToString(", ")
            } else {
                ytMusicLabel
            }
            stringResource(R.string.audio_quality_lossless_summary, sourcesSummary)
        } else {
            when (audioQuality) {
                AudioQuality.AUTO -> stringResource(R.string.audio_quality_auto)
                AudioQuality.HIGHEST -> stringResource(R.string.audio_quality_highest)
                AudioQuality.HIGH -> stringResource(R.string.audio_quality_high)
                AudioQuality.LOW -> stringResource(R.string.audio_quality_low)
            }
        }
        val effectiveTransitionMode = when {
            transitionMode != TransitionMode.OFF -> transitionMode
            automixEnabled -> TransitionMode.AUTOMIX
            crossfadeEnabled -> TransitionMode.CROSSFADE
            else -> TransitionMode.OFF
        }
        val transitionsDescription = when (effectiveTransitionMode) {
            TransitionMode.CROSSMIX -> stringResource(R.string.transition_mode_crossmix)
            TransitionMode.AUTOMIX -> stringResource(
                R.string.transitions_player_summary_automix,
                crossfadeDurationSeconds.roundToInt(),
            )
            TransitionMode.CROSSFADE -> stringResource(
                R.string.transitions_player_summary_crossfade,
                crossfadeDurationSeconds.roundToInt(),
            )
            TransitionMode.OFF -> stringResource(R.string.disabled)
        }

        val outputs = playerConnection?.service?.audioOutputs
        val devices by remember(outputs) { outputs?.devices ?: MutableStateFlow(emptyList()) }.collectAsStateWithLifecycle(emptyList())
        val usbDac = devices.firstOrNull { it.kind == AudioOutputs.Kind.USB }
        val bluetoothDevice = devices.firstOrNull { it.isActive && it.kind == AudioOutputs.Kind.BLUETOOTH }
        val passStatusLabel = when {
            usbDac != null -> stringResource(R.string.audiopass_kind_usb)
            bluetoothDevice != null -> stringResource(R.string.audiopass_status_bluetooth)
            else -> stringResource(R.string.audiopass_status_none)
        }
        val passSubtitle = when {
            usbDac != null -> usbDac.name.ifBlank { stringResource(R.string.audiopass_status_connected) }
            bluetoothDevice != null -> bluetoothDevice.name.ifBlank { stringResource(R.string.audiopass_status_connected) }
            else -> stringResource(R.string.audiopass_status_none_hint)
        }
        val qualityResolution = when {
            losslessEnabled -> 1f
            audioQuality == AudioQuality.HIGHEST -> 0.85f
            audioQuality == AudioQuality.HIGH -> 0.65f
            audioQuality == AudioQuality.AUTO -> 0.55f
            audioQuality == AudioQuality.LOW -> 0.15f
            else -> 0.55f
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
        ) {
            Text(
                text = stringResource(R.string.audio_lab_playback_section),
                style = MaterialTheme.typography.groupTitle,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
            ) {
                SummarySketchCard(
                    title = stringResource(R.string.audio_lab_quality_title),
                    subtitle = qualityDescription,
                    active = losslessEnabled,
                    onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_QUALITY) },
                    modifier = Modifier.weight(1f),
                    sketch = {
                        QualitySketch(
                            resolution = qualityResolution,
                            active = losslessEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                        )
                    },
                )

                val transitionsActive = effectiveTransitionMode != TransitionMode.OFF
                SummarySketchCard(
                    title = stringResource(R.string.audio_lab_transitions_title),
                    subtitle = transitionsDescription,
                    active = transitionsActive,
                    onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_TRANSITIONS) },
                    modifier = Modifier.weight(1f),
                    sketch = {
                        TransitionSketch(
                            active = transitionsActive,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                        )
                    },
                )
            }

            AudioPassHubCard(
                statusLabel = passStatusLabel,
                subtitle = passSubtitle,
                active = usbDac != null,
                onClick = { navController.navigate(SettingsRoutes.AUDIO_LAB_PASS) },
                sketch = {
                    PassSketch(
                        plugged = usbDac != null,
                        modifier = Modifier.size(width = 92.dp, height = 56.dp),
                    )
                },
            )
        }
    }
}

internal fun outputKindOf(kind: AudioSignalPathState.OutputDeviceKind): re.muwmix.yuma.playback.audio.AudioOutputs.Kind =
    when (kind) {
        AudioSignalPathState.OutputDeviceKind.USB_DAC -> re.muwmix.yuma.playback.audio.AudioOutputs.Kind.USB
        AudioSignalPathState.OutputDeviceKind.BLUETOOTH -> re.muwmix.yuma.playback.audio.AudioOutputs.Kind.BLUETOOTH
        AudioSignalPathState.OutputDeviceKind.WIRED -> re.muwmix.yuma.playback.audio.AudioOutputs.Kind.WIRED
        AudioSignalPathState.OutputDeviceKind.HDMI -> re.muwmix.yuma.playback.audio.AudioOutputs.Kind.HDMI
        AudioSignalPathState.OutputDeviceKind.SPEAKER -> re.muwmix.yuma.playback.audio.AudioOutputs.Kind.PHONE
    }

private const val AutoEqMaxBytes = 256 * 1024

/** Lê no máximo [limit] bytes (InputStream.readNBytes só existe a partir da API 33). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var remaining = limit
    while (remaining > 0) {
        val read = read(buffer, 0, minOf(buffer.size, remaining))
        if (read < 0) break
        out.write(buffer, 0, read)
        remaining -= read
    }
    return out.toByteArray()
}
