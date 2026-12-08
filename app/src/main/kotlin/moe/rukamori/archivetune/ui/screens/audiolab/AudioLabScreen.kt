/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.audiolab

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.flow.MutableStateFlow
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.audiodsp.AudioLabEqPresets
import moe.rukamori.archivetune.audiodsp.AudioLabSoundProfiles
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.AutomixEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeDurationKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.DeviceAudioProfilesKey
import moe.rukamori.archivetune.constants.EnableLosslessKey
import moe.rukamori.archivetune.constants.LosslessProviderOrderKey
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.constants.PlaybackSourceKey
import moe.rukamori.archivetune.constants.QobuzAppIdKey
import moe.rukamori.archivetune.constants.QobuzAppSecretKey
import moe.rukamori.archivetune.constants.QobuzUserAuthTokenKey
import moe.rukamori.archivetune.constants.TransitionMode
import moe.rukamori.archivetune.constants.TransitionModeKey
import moe.rukamori.archivetune.playback.audio.AudioOutputs
import moe.rukamori.archivetune.playback.audio.AudioSignalPathState
import moe.rukamori.archivetune.playback.audio.DeviceAudioProfileMap
import moe.rukamori.archivetune.playback.audio.DeviceAudioProfileMode
import moe.rukamori.archivetune.ui.component.ActionPromptDialog
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.screens.settings.components.YumaSettingsScaffold
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.AudioLabViewModel
import kotlin.math.roundToInt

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
    val (qobuzAppId) = rememberPreference(QobuzAppIdKey, defaultValue = "")
    val (qobuzAppSecret) = rememberPreference(QobuzAppSecretKey, defaultValue = "")
    val (qobuzUserAuthToken) = rememberPreference(QobuzUserAuthTokenKey, defaultValue = "")
    val context = LocalContext.current
    val signalPath by remember(playerConnection) {
        playerConnection?.service?.audioSignalPath ?: MutableStateFlow(AudioSignalPathState())
    }.collectAsStateWithLifecycle(AudioSignalPathState())
    val (audioNormalization, onAudioNormalizationChange) = rememberPreference(AudioNormalizationKey, defaultValue = false)
    val (crossfadeEnabled, onCrossfadeEnabledChange) = rememberPreference(CrossfadeEnabledKey, defaultValue = false)
    val (crossfadeDurationSeconds) = rememberPreference(CrossfadeDurationKey, defaultValue = 5f)
    val (automixEnabled, onAutomixEnabledChange) = rememberPreference(AutomixEnabledKey, defaultValue = false)
    val (transitionMode, onTransitionModeChange) = rememberEnumPreference(TransitionModeKey, defaultValue = TransitionMode.OFF)
    val (deviceProfilesRaw, onDeviceProfilesRawChange) = rememberPreference(DeviceAudioProfilesKey, defaultValue = "")
    val deviceProfiles = remember(deviceProfilesRaw) { DeviceAudioProfileMap.parse(deviceProfilesRaw) }

    LaunchedEffect(signalPath.output.deviceKind, deviceProfiles) {
        if (isPlaying && deviceProfiles.modeFor(signalPath.output.deviceKind) == DeviceAudioProfileMode.PURE_AUDIO) {
            if (state.eq.enabled || state.stage.enabled || state.reverb.enabled || state.loudness.enabled || state.spatial.enabled || state.eightD.enabled) {
                viewModel.resetAllFx()
            }
            if (audioNormalization) onAudioNormalizationChange(false)
            if (crossfadeEnabled) onCrossfadeEnabledChange(false)
            if (automixEnabled) onAutomixEnabledChange(false)
            if (transitionMode != TransitionMode.OFF) onTransitionModeChange(TransitionMode.OFF)
        }
    }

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
            onNavigateEq = { navController.navigate("settings/audio_lab/equalizer") },
            onNavigateStage = { navController.navigate("settings/audio_lab/stage") },
            onNavigateFx = { navController.navigate("settings/audio_lab/fx") },
            modifier = Modifier.padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
        )

        Spacer(Modifier.height(SettingsDimensions.SectionSpacing))

        val isPureAudioActive =
            !state.eq.enabled &&
                !state.stage.enabled &&
                activeFxCount == 0 &&
                !audioNormalization &&
                !crossfadeEnabled &&
                !automixEnabled &&
                transitionMode == TransitionMode.OFF

        val routeSnapshot = remember(signalPath, isPureAudioActive, isPlaying) {
            val sr = signalPath.decoder.sampleRateHz.takeIf { it > 0 } ?: signalPath.source.sampleRateHz
            val bits = signalPath.decoder.bitDepth.takeIf { it > 0 } ?: signalPath.source.bitsPerSample
            val outRate = signalPath.output.sampleRateHz.takeIf { it > 0 }
            val outName = signalPath.output.deviceName.ifBlank { signalPath.output.deviceKind.name }
            val outKind = when (signalPath.output.deviceKind.name.uppercase()) {
                "USB" -> moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind.USB
                "BLUETOOTH" -> moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind.BLUETOOTH
                "WIRED" -> moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind.WIRED
                "HDMI" -> moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind.HDMI
                else -> moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind.PHONE
            }
            val fakeDevice = moe.rukamori.archivetune.playback.audio.AudioOutputs.Device(
                id = 0,
                type = 0,
                name = outName,
                kind = outKind,
                isActive = true,
                isChosen = false,
                maxSampleRate = outRate,
            )
            val fakeMixer = if (outRate != null) {
                moe.rukamori.archivetune.playback.audio.AudioOutputs.Mixer(
                    deviceName = outName,
                    sampleRate = outRate,
                    encoding = 0,
                    bitPerfect = signalPath.dsp.activeProcessors.isEmpty() &&
                        isPureAudioActive &&
                        outRate == sr &&
                        outKind == moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind.USB,
                )
            } else {
                null
            }
            if (sr > 0) {
                moe.rukamori.archivetune.playback.audio.AudioRouteDiagnostics.buildSnapshot(
                    sourceMime = signalPath.source.codec.ifBlank { if (signalPath.source.isLossless) "audio/flac" else "audio/pcm" },
                    sourceSampleRateHz = sr,
                    sourceBitDepth = bits.takeIf { it > 0 },
                    dspActive = signalPath.dsp.activeProcessors.isNotEmpty() || !isPureAudioActive,
                    activeDevice = fakeDevice,
                    mixer = fakeMixer,
                    bluetoothState = moe.rukamori.archivetune.playback.audio.BluetoothCodecWatcher.State.None,
                    systemMixerRateHz = outRate ?: 48_000,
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
            shape = RoundedCornerShape(20.dp),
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
                        viewModel.resetAllFx()
                        onAudioNormalizationChange(false)
                        onCrossfadeEnabledChange(false)
                        onAutomixEnabledChange(false)
                        onTransitionModeChange(TransitionMode.OFF)
                        Toast.makeText(
                            context,
                            context.getString(R.string.pure_audio_applied_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    enabled = !isPureAudioActive,
                    modifier = Modifier.fillMaxWidth(),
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
            shape = RoundedCornerShape(20.dp),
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
                    AudioSignalPathState.OutputDeviceKind.USB_DAC to "USB DAC",
                    AudioSignalPathState.OutputDeviceKind.BLUETOOTH to "Bluetooth",
                    AudioSignalPathState.OutputDeviceKind.WIRED to "Com fio",
                    AudioSignalPathState.OutputDeviceKind.SPEAKER to "Alto-falante",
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
        val autoEqImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val text = runCatching {
                autoEqContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull().orEmpty()
            val parsed = moe.rukamori.archivetune.playback.audio.AutoEqParser.parseParametricText(text)
            if (parsed != null) {
                viewModel.applyAutoEq(parsed)
                android.widget.Toast.makeText(
                    autoEqContext,
                    "AutoEQ aplicado (${parsed.bandGainsDb.size} bandas, preamp ${parsed.preampDb} dB)",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            } else {
                android.widget.Toast.makeText(
                    autoEqContext,
                    "Arquivo AutoEQ inválido (esperado formato ParametricEQ .txt)",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            shape = RoundedCornerShape(20.dp),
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
                        text = "AutoEQ por fone (opcional)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    androidx.compose.material3.TextButton(
                        onClick = { autoEqImportLauncher.launch(arrayOf("text/plain", "*/*")) },
                    ) {
                        Text("Importar .txt")
                    }
                }
                Text(
                    text = "Curvas paramétricas calibradas para fones populares. Desligado por padrão (Áudio Puro).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    moe.rukamori.archivetune.playback.audio.AutoEqParser.builtInProfiles.forEach { profile ->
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
            StageHubCard(
                enabled = state.stage.enabled,
                presetLabel = stagePresetLabel(state.stage.presetId),
                sourcesCount = state.stage.objects.size,
                onClick = { navController.navigate("settings/audio_lab/stage") },
                sketch = {
                    StageSketch(
                        stage = state.stage,
                        isPlaying = isPlaying,
                        stageLevelsProvider = { viewModel.stageLevels },
                        modifier = Modifier.size(width = 116.dp, height = 96.dp),
                    )
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
            ) {
                val eqPresetName = AudioLabEqPresets.byId(state.eq.presetId)?.name ?: stringResource(R.string.custom)
                SummarySketchCard(
                    title = stringResource(R.string.audio_lab_eq_title),
                    subtitle = if (state.eq.enabled) eqPresetName else stringResource(R.string.disabled),
                    active = state.eq.enabled,
                    onClick = { navController.navigate("settings/audio_lab/equalizer") },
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
                    onClick = { navController.navigate("settings/audio_lab/fx") },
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
        val qobuzReady = qobuzAppId.isNotBlank() && qobuzAppSecret.isNotBlank() && qobuzUserAuthToken.isNotBlank()
        val qobuzLabel = stringResource(R.string.provider_qobuz)
        val ytMusicLabel = stringResource(R.string.provider_yt_music)
        val activeLosslessProviders = providerOrderRaw
            .split(",")
            .map { it.trim() }
            .mapNotNull { id ->
                when (id) {
                    "qbdlx" -> if (qobuzReady) qobuzLabel else null
                    else -> null
                }
            }
            .distinct()
        val qualityDescription = if (losslessEnabled) {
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
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
            ) {
                SummarySketchCard(
                    title = stringResource(R.string.audio_lab_quality_title),
                    subtitle = qualityDescription,
                    active = losslessEnabled,
                    onClick = { navController.navigate("settings/audio_lab/quality") },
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
                    onClick = { navController.navigate("settings/audio_lab/transitions") },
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
                onClick = { navController.navigate("settings/audio_lab/pass") },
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
