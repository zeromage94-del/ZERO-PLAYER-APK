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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarAudioProfiles
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.car.CarVoiceCommandParser
import re.muwmix.yuma.constants.CarAutoplayKey
import re.muwmix.yuma.constants.CarBluetoothAddressesKey
import re.muwmix.yuma.constants.CarEqAutoEnabledKey
import re.muwmix.yuma.constants.CarEqDefaultProfileKey
import re.muwmix.yuma.constants.CarOpenScreenKey
import re.muwmix.yuma.constants.CarVoiceHandsFreeKey
import re.muwmix.yuma.constants.CarVoiceWakeWordKey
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
    val (autoplay, onAutoplayChange) = rememberPreference(CarAutoplayKey, false)
    val (openScreen, onOpenScreenChange) = rememberPreference(CarOpenScreenKey, true)
    val (chosen, onChosenChange) = rememberPreference(CarBluetoothAddressesKey, emptySet())
    val (carEqAuto, onCarEqAutoChange) = rememberPreference(CarEqAutoEnabledKey, true)
    val (carEqProfileId, onCarEqProfileChange) = rememberPreference(CarEqDefaultProfileKey, CarAudioProfiles.AUTO_DETECT_ID)
    val (wakeWord, onWakeWordChange) = rememberPreference(CarVoiceWakeWordKey, CarVoiceCommandParser.DEFAULT_WAKE_WORD)
    val (handsFree, onHandsFreeChange) = rememberPreference(CarVoiceHandsFreeKey, false)

    var devices by remember { mutableStateOf(emptyList<PairedAudioDevice>()) }
    LifecycleResumeEffect(Unit) {
        // Volta aqui depois de parear o carro nos ajustes do Android.
        devices = context.pairedAudioDevices()
        onPauseOrDispose { }
    }

    val permissionDenied = stringResource(R.string.car_bluetooth_permission)
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                devices = context.pairedAudioDevices()
                onAutoplayChange(true)
            } else {
                Toast.makeText(context, permissionDenied, Toast.LENGTH_LONG).show()
            }
        }

    val micPermissionDenied = stringResource(R.string.car_voice_mic_permission)
    val micPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                onHandsFreeChange(true)
            } else {
                Toast.makeText(context, micPermissionDenied, Toast.LENGTH_LONG).show()
            }
        }

    val eqProfileOptions = remember {
        listOf(CarAudioProfiles.AUTO_DETECT_ID) + CarAudioProfiles.All.map { it.id } + listOf(CarAudioProfiles.OFF_ID)
    }
    val autoDetectLabel = stringResource(R.string.car_eq_profile_auto)
    val offLabel = stringResource(R.string.car_eq_profile_off)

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
        }

        PreferenceGroup(title = stringResource(R.string.car_voice_section)) {
            item {
                EditTextPreference(
                    title = { Text(stringResource(R.string.car_voice_wake_word_title)) },
                    icon = { Icon(painterResource(R.drawable.mic), null) },
                    value = wakeWord.ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD },
                    onValueChange = { raw ->
                        onWakeWordChange(raw.trim().ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD })
                    },
                )
            }
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_voice_hands_free_title)) },
                    description = stringResource(R.string.car_voice_hands_free_desc, wakeWord.ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD }),
                    icon = { Icon(painterResource(R.drawable.mic), null) },
                    checked = handsFree,
                    onCheckedChange = { enabled ->
                        if (enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            onHandsFreeChange(enabled)
                        }
                    },
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.car_eq_section)) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.car_eq_auto_title)) },
                    description = stringResource(R.string.car_eq_auto_desc),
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
                            else -> CarAudioProfiles.byId(id)?.displayName ?: autoDetectLabel
                        }
                    },
                    onValueSelected = onCarEqProfileChange,
                )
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
                            description = detectedEq?.let { stringResource(R.string.car_eq_detected_device, it.displayName) },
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
