/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.car

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.R
import timber.log.Timber

/**
 * Fallback interativo para o Android 17+ (`cmd audio set-hardening enable`):
 * quando o sistema bloqueia início silencioso de áudio/serviço em segundo plano ao conectar ao
 * Bluetooth do carro, exibe uma notificação clicável que abre o Modo Carro e inicia a reprodução
 * com isenção legítima de primeiro plano.
 */
object CarConnectionNotification {
    const val EXTRA_CAR_PLAY_NOW = "re.muwmix.yuma.EXTRA_CAR_PLAY_NOW"
    private const val CHANNEL_ID = "car_mode_prompt"
    private const val NOTIFICATION_ID = 4910
    private const val REQUEST_CODE = 4911

    fun showTapToPlay(
        context: Context,
        deviceName: String? = null,
    ) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Timber.tag("CarMode").i("Tap-to-play notification skipped: POST_NOTIFICATIONS not granted")
            return
        }
        ensureChannel(app)
        val launchIntent =
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_CAR_PLAY_NOW, true)
            }
        val pendingIntent =
            PendingIntent.getActivity(
                app,
                REQUEST_CODE,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val label = deviceName?.takeIf(String::isNotBlank) ?: app.getString(R.string.car_mode_channel_name)
        val notification =
            NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.play)
                .setContentTitle(app.getString(R.string.car_mode_tap_to_play_title))
                .setContentText(app.getString(R.string.car_mode_tap_to_play_body, label))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .addAction(
                    R.drawable.play,
                    app.getString(R.string.car_mode_tap_to_play_action),
                    pendingIntent,
                )
                .build()
        runCatching { NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification) }
            .onFailure { Timber.tag("CarMode").w(it, "Could not post Car Mode tap-to-play notification") }
    }

    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID) }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.car_mode_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            )
        manager.createNotificationChannel(channel)
    }
}
