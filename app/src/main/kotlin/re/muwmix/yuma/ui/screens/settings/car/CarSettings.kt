/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings.car

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarAudioProfiles
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.car.CarVoiceCommandParser
import re.muwmix.yuma.constants.CarAutoplayKey
import re.muwmix.yuma.constants.CarBluetoothAddressesKey
import re.muwmix.yuma.constants.CarEqAutoEnabledKey
import re.muwmix.yuma.constants.CarEqCustomCurvesJsonKey
import re.muwmix.yuma.constants.CarEqDefaultProfileKey
import re.muwmix.yuma.constants.CarEqDeviceMapJsonKey
import re.muwmix.yuma.constants.CarLightweightStreamingKey
import re.muwmix.yuma.constants.CarOpenScreenKey
import re.muwmix.yuma.constants.CarVoiceHandsFreeKey
import re.muwmix.yuma.constants.CarVoiceWakeWordKey
import re.muwmix.yuma.constants.CarWaveGestureKey
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.component.EditTextPreference
import re.muwmix.yuma.ui.component.ListPreference
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberPreference

private data class PairedAudioDevice(
    val address: String,
    val name: String,
)

@Composable
fun CarSettings(navController: NavController) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val (autoplay, onAutoplayChange) = rememberPreference(CarAutoplayKey, false)
    val (openScreen, onOpenScreenChange) = rememberPreference(CarOpenScreenKey, true)
    val (chosen, onChosenChange) = rememberPreference(CarBluetoothAddressesKey, emptySet())
    val (carEqAuto, onCarEqAutoChange) = rememberPreference(CarEqAutoEnabledKey, true)
    val (carEqProfileId, onCarEqProfileChange) = rememberPreference(CarEqDefaultProfileKey, CarAudioProfiles.AUTO_DETECT_ID)
    val (carEqDeviceMapRaw, onCarEqDeviceMapRawChange) = rememberPreference(CarEqDeviceMapJsonKey, "")
    val (customCurvesRaw, onCustomCurvesRawChange) = rememberPreference(CarEqCustomCurvesJsonKey, "")
    val deviceOverrides = remember(carEqDeviceMapRaw) { CarAudioProfiles.decodeDeviceMap(carEqDeviceMapRaw) }
    val customCurves = remember(customCurvesRaw) { CarAudioProfiles.decodeCustomCurves(customCurvesRaw) }
    val playerConnection = LocalPlayerConnection.current
    val (wakeWord, onWakeWordChange) = rememberPreference(CarVoiceWakeWordKey, CarVoiceCommandParser.DEFAULT_WAKE_WORD)
    val (handsFreeVoice, onHandsFreeVoiceChange) = rememberPreference(CarVoiceHandsFreeKey, true)
    val (waveVoice, onWaveVoiceChange) = rememberPreference(CarWaveGestureKey, true)
    val (lightweightStreaming, onLightweightStreamingChange) = rememberPreference(CarLightweightStreamingKey, true)

    var devices by remember { mutableStateOf(emptyList<PairedAudioDevice>()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        // Volta aqui depois de parear o carro nos ajustes do Android.
        val job = scope.launch {
            devices = withContext(Dispatchers.IO) { context.pairedAudioDevices() }
        }
        onPauseOrDispose { job.cancel() }
    }

    val permissionDenied = stringResource(R.string.car_bluetooth_permission)
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                scope.launch {
                    devices = withContext(Dispatchers.IO) { context.pairedAudioDevices() }
                }
                onAutoplayChange(true)
            } else {
                Toast.makeText(context, permissionDenied, Toast.LENGTH_LONG).show()
            }
        }

    val micPermissionDenied = stringResource(R.string.car_voice_mic_permission)
    val micPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                onHandsFreeVoiceChange(true)
            } else {
                onHandsFreeVoiceChange(false)
                Toast.makeText(context, micPermissionDenied, Toast.LENGTH_LONG).show()
            }
        }

    val eqProfileOptions = remember {
        listOf(CarAudioProfiles.AUTO_DETECT_ID) + CarAudioProfiles.All.map { it.id } + listOf(CarAudioProfiles.OFF_ID)
    }
    val autoDetectLabel = stringResource(R.string.car_eq_profile_auto)
    val offLabel = stringResource(R.string.car_eq_profile_off)
    val speakerLabel = stringResource(R.string.car_bt_speaker_device)
    val wiredLabel = stringResource(R.string.car_bt_wired_device)

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.car_mode)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        PreferenceGroup(title = stringResource(R.string.car_mode)) {
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.car_mode_open)) },
                    description = stringResource(R.string.car_mode_desc),
                    icon = { Icon(painterResource(R.drawable.car), null) },
                    onClick = CarMode::open,
                )
            }
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_autoplay)) },
                    description = stringResource(R.string.car_autoplay_desc),
                    icon = { Icon(painterResource(R.drawable.play), null) },
                    checked = autoplay,
                    onCheckedChange = { isOn ->
                        if (isOn && !context.canReadBluetooth()) {
                            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        } else {
                            onAutoplayChange(isOn)
                        }
                    },
                )
            }
            item(visible = autoplay) {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_open_screen)) },
                    description = stringResource(R.string.car_open_screen_desc),
                    icon = { Icon(painterResource(R.drawable.car), null) },
                    checked = openScreen,
                    onCheckedChange = onOpenScreenChange,
                )
            }
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_lightweight_streaming_title)) },
                    description = stringResource(R.string.car_lightweight_streaming_desc),
                    icon = { Icon(painterResource(R.drawable.android_cell), null) },
                    checked = lightweightStreaming,
                    onCheckedChange = onLightweightStreamingChange,
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.car_voice_section)) {
            item {
                val activeWakeWord = wakeWord.ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD }
                EditTextPreference(
                    title = { Text(stringResource(R.string.car_voice_wake_word_title)) },
                    icon = { Icon(painterResource(R.drawable.mic), null) },
                    value = activeWakeWord,
                    onValueChange = { raw ->
                        onWakeWordChange(raw.trim().ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD })
                    },
                )
            }
            item {
                val activeWakeWord = wakeWord.ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD }
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_voice_hands_free_title)) },
                    description = stringResource(R.string.car_voice_hands_free_desc, activeWakeWord),
                    icon = { Icon(painterResource(R.drawable.mic), null) },
                    checked = handsFreeVoice,
                    onCheckedChange = { isOn ->
                        if (isOn && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            onHandsFreeVoiceChange(isOn)
                        }
                    },
                )
            }
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_wave_setting_title)) },
                    description = stringResource(R.string.car_wave_setting_desc),
                    icon = { Icon(painterResource(R.drawable.mic), null) },
                    checked = waveVoice,
                    onCheckedChange = onWaveVoiceChange,
                )
            }
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.car_assistant_tip_title)) },
                    description = stringResource(R.string.car_assistant_tip_desc),
                    icon = { Icon(painterResource(R.drawable.mic), null) },
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.car_bt_eq_section)) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_bt_eq_auto_title)) },
                    description = stringResource(R.string.car_bt_eq_auto_desc),
                    icon = { Icon(painterResource(R.drawable.equalizer), null) },
                    checked = carEqAuto,
                    onCheckedChange = onCarEqAutoChange,
                )
            }
            item(visible = carEqAuto) {
                ListPreference(
                    title = { Text(stringResource(R.string.car_eq_profile_title)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    selectedValue = carEqProfileId.ifBlank { CarAudioProfiles.AUTO_DETECT_ID },
                    values = eqProfileOptions,
                    valueText = { id ->
                        when (id) {
                            CarAudioProfiles.AUTO_DETECT_ID -> autoDetectLabel
                            CarAudioProfiles.OFF_ID -> offLabel
                            else -> CarAudioProfiles.byId(id)?.localizedName(LocalResources.current) ?: autoDetectLabel
                        }
                    },
                    onValueSelected = onCarEqProfileChange,
                )
            }
            if (carEqAuto) {
                val allBindableDevices =
                    devices +
                        listOf(
                            PairedAudioDevice(CarAudioProfiles.PHONE_SPEAKER_KEY, speakerLabel),
                            PairedAudioDevice(CarAudioProfiles.WIRED_HEADSET_KEY, wiredLabel),
                        )
                val connectedName = playerConnection?.connectedCarName?.value
                val saveTargetDevice =
                    devices.firstOrNull { connectedName != null && it.name.equals(connectedName, ignoreCase = true) }
                        ?: PairedAudioDevice(CarAudioProfiles.PHONE_SPEAKER_KEY, speakerLabel)
                if (playerConnection != null) {
                    item {
                        PreferenceEntry(
                            title = { Text(stringResource(R.string.car_bt_save_current_eq_title, saveTargetDevice.name)) },
                            description = stringResource(R.string.car_bt_save_current_eq_desc),
                            icon = { Icon(painterResource(R.drawable.equalizer), null) },
                            onClick = {
                                val eqState = playerConnection.service.audioLabStore.state.value.eq
                                val nextCurves = customCurves.toMutableMap()
                                nextCurves[saveTargetDevice.address] =
                                    CarAudioProfiles.SavedDeviceEqCurve(
                                        label = saveTargetDevice.name,
                                        preampDb = eqState.preampDb,
                                        gainsDb = eqState.bandGainsDb,
                                    )
                                onCustomCurvesRawChange(CarAudioProfiles.encodeCustomCurves(nextCurves))
                                val nextMap = deviceOverrides.toMutableMap()
                                nextMap[saveTargetDevice.address] = CarAudioProfiles.CUSTOM_SAVED_ID
                                onCarEqDeviceMapRawChange(CarAudioProfiles.encodeDeviceMap(nextMap))
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.car_bt_save_current_eq_done, saveTargetDevice.name),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    }
                }
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.car_bt_bind_device_title)) },
                        description = stringResource(R.string.car_bt_bind_device_desc),
                        icon = { Icon(painterResource(R.drawable.bluetooth), null) },
                    )
                }
                allBindableDevices.forEach { device ->
                    val hasCustom = device.address in customCurves
                    val boundId = deviceOverrides[device.address] ?: if (hasCustom) CarAudioProfiles.CUSTOM_SAVED_ID else CarAudioProfiles.AUTO_DETECT_ID
                    val autoDetected = CarAudioProfiles.detectFromDeviceName(device.name)
                    val perDeviceOptions =
                        if (hasCustom) {
                            listOf(CarAudioProfiles.CUSTOM_SAVED_ID) + eqProfileOptions
                        } else {
                            eqProfileOptions
                        }
                    item {
                        ListPreference(
                            title = { Text(device.name) },
                            icon = { Icon(painterResource(R.drawable.equalizer), null) },
                            selectedValue = boundId,
                            values = perDeviceOptions,
                            valueText = { id ->
                                when (id) {
                                    CarAudioProfiles.CUSTOM_SAVED_ID -> stringResource(R.string.car_profile_custom, device.name)
                                    CarAudioProfiles.AUTO_DETECT_ID ->
                                        if (autoDetected != null) {
                                            "$autoDetectLabel (${autoDetected.localizedShortName(LocalResources.current)})"
                                        } else {
                                            autoDetectLabel
                                        }
                                    CarAudioProfiles.OFF_ID -> offLabel
                                    else -> CarAudioProfiles.byId(id)?.localizedName(LocalResources.current) ?: autoDetectLabel
                                }
                            },
                            onValueSelected = { picked ->
                                val nextMap = deviceOverrides.toMutableMap()
                                if (picked == CarAudioProfiles.AUTO_DETECT_ID) {
                                    nextMap.remove(device.address)
                                    if (hasCustom) {
                                        val nextCurves = customCurves.toMutableMap().apply { remove(device.address) }
                                        onCustomCurvesRawChange(CarAudioProfiles.encodeCustomCurves(nextCurves))
                                    }
                                } else {
                                    nextMap[device.address] = picked
                                }
                                onCarEqDeviceMapRawChange(CarAudioProfiles.encodeDeviceMap(nextMap))
                            },
                        )
                    }
                }
            }
        }

        if (autoplay || carEqAuto) {
            PreferenceGroup(title = stringResource(R.string.car_my_car)) {
                item {
                    PreferenceEntry(
                        title = {
                            Text(
                                stringResource(
                                    if (chosen.isEmpty()) R.string.car_detected_automatically else R.string.car_only_chosen,
                                ),
                            )
                        },
                        description =
                            stringResource(if (devices.isEmpty()) R.string.car_no_devices else R.string.car_choose_device),
                        icon = { Icon(painterResource(R.drawable.bluetooth), null) },
                    )
                }
                devices.forEach { device ->
                    val detectedEq = CarAudioProfiles.detectFromDeviceName(device.name)
                    item {
                        SwitchPreference(
                            title = { Text(device.name) },
                            description = detectedEq?.let { stringResource(R.string.car_eq_detected_device, it.localizedName(resources)) },
                            icon = { Icon(painterResource(R.drawable.bluetooth), null) },
                            checked = device.address in chosen,
                            onCheckedChange = { isCar ->
                                onChosenChange(if (isCar) chosen + device.address else chosen - device.address)
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun Context.canReadBluetooth(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

/** Relógio e celular pareados ficam de fora; aparelho que não informa o tipo aparece, por garantia. */
private fun Context.pairedAudioDevices(): List<PairedAudioDevice> =
    try {
        getSystemService(BluetoothManager::class.java)
            ?.adapter
            ?.bondedDevices
            .orEmpty()
            .filter {
                val major = it.bluetoothClass?.majorDeviceClass
                major == null ||
                    major == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                    major == BluetoothClass.Device.Major.UNCATEGORIZED
            }.map { PairedAudioDevice(it.address, it.name?.ifBlank { null } ?: it.address) }
            .sortedBy { it.name.lowercase() }
    } catch (_: SecurityException) {
        emptyList()
    }
