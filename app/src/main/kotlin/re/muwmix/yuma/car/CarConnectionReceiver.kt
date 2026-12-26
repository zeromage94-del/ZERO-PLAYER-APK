/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.car

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.constants.CarAutoplayKey
import re.muwmix.yuma.constants.CarBluetoothAddressesKey
import re.muwmix.yuma.constants.CarOpenScreenKey
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber

/**
 * Recebe a conexão do carro mesmo com o app fechado. Declarado desligado no manifesto e ligado só com a
 * opção ativa: senão cada relógio ou fone que conecta acordaria o app à toa.
 */
class CarConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action
        if (action != BluetoothDevice.ACTION_ACL_CONNECTED && action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val device =
            IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        // Sem a permissão de Bluetooth o tipo é desconhecido, e só vale o aparelho marcado.
        val deviceClass =
            try {
                device.bluetoothClass?.deviceClass
            } catch (_: SecurityException) {
                null
            }
        val deviceName =
            try {
                device.name
            } catch (_: SecurityException) {
                null
            }
        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeout(RECEIVER_TIMEOUT_MS) {
                    val prefs = appContext.dataStore.data.first()
                    if (prefs[CarAutoplayKey] != true) return@withTimeout
                    if (!isCarDevice(device.address, deviceClass, prefs[CarBluetoothAddressesKey].orEmpty(), deviceName)) return@withTimeout
                    if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
                        CarMode.onCarDisconnected()
                        return@withTimeout
                    }
                    if (prefs[CarOpenScreenKey] != false) CarMode.onCarConnected()
                    // Permitido em segundo plano na maioria das versões; no Android 17+ sob hardening,
                    // se o sistema recusar FGS/áudio silencioso, cai para notificação interativa.
                    try {
                        ContextCompat.startForegroundService(
                            appContext,
                            Intent(appContext, MusicService::class.java)
                                .setAction(ACTION_CAR_CONNECTED)
                                .putExtra(EXTRA_CAR_DEVICE_NAME, deviceName),
                        )
                    } catch (blocked: Exception) {
                        Timber.tag("CarMode").w(blocked, "Background FGS blocked for car; showing tap-to-play notification")
                        CarConnectionNotification.showTapToPlay(appContext, deviceName)
                    }
                }
            } catch (e: Exception) {
                Timber.tag("CarMode").w(e, "Could not start playback for the car")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val RECEIVER_TIMEOUT_MS = 7_000L
        const val ACTION_CAR_CONNECTED = "re.muwmix.yuma.CAR_CONNECTED"
        const val EXTRA_CAR_DEVICE_NAME = "re.muwmix.yuma.EXTRA_CAR_DEVICE_NAME"

        fun setEnabled(
            context: Context,
            enabled: Boolean,
        ) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, CarConnectionReceiver::class.java),
                if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                },
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
