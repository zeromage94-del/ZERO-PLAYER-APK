/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.car

import android.bluetooth.BluetoothClass
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri

/**
 * Se o aparelho Bluetooth é o carro. Com algum aparelho marcado pela pessoa, só ele vale; sem nenhum,
 * vale o tipo que o aparelho informa (muitos carros se anunciam como viva-voz).
 */
internal fun isCarDevice(
    address: String?,
    deviceClass: Int?,
    chosenAddresses: Set<String>,
    deviceName: String? = null,
): Boolean =
    if (chosenAddresses.isNotEmpty()) {
        address in chosenAddresses
    } else {
        deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
            deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE ||
            CarAudioProfiles.detectFromDeviceName(deviceName)?.category == AudioProfileCategory.CAR
    }

/** O som já sai pelo carro. Antes disso, tocar faria a música sair no alto-falante do celular. */
internal fun Context.isCarAudioReady(): Boolean = hasBluetoothAudioOutput() || isAndroidAutoConnected()

private fun Context.hasBluetoothAudioOutput(): Boolean =
    getSystemService(AudioManager::class.java)
        ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .orEmpty()
        .any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                        (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                    )
        }

/** Mesma consulta da biblioteca `androidx.car.app` (CarConnection), sem trazer a biblioteca inteira. */
internal fun Context.isAndroidAutoConnected(): Boolean =
    runCatching {
        contentResolver.query(CarConnectionUri, arrayOf(CarConnectionColumn), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(CarConnectionColumn)
            column >= 0 && cursor.moveToNext() && cursor.getInt(column) == CarConnectionProjection
        }
    }.getOrNull() == true

private val CarConnectionUri: Uri by lazy { Uri.parse("content://androidx.car.app.connection") }
private const val CarConnectionColumn = "CarConnectionState"
private const val CarConnectionProjection = 2
