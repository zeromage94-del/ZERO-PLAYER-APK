/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

/**
 * Stops the downloads when the app is closed from the recent apps. Android only reports that to
 * services that were started: with Qobuz downloads and nothing playing there is no other one, as
 * their foreground service belongs to WorkManager. It does no work of its own; Android stops it some
 * time after the app leaves the screen, unless a download is running.
 */
@AndroidEntryPoint
class DownloadTaskRemovedService : Service() {
    @Inject
    lateinit var downloadCanceller: dagger.Lazy<DownloadCanceller>

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int = START_NOT_STICKY

    override fun onTaskRemoved(rootIntent: Intent?) {
        downloadCanceller.get().onTaskRemoved()
        stopSelf()
    }

    companion object {
        fun start(context: Context) {
            try {
                context.startService(Intent(context, DownloadTaskRemovedService::class.java))
            } catch (error: IllegalStateException) {
                // Android 12+ bloqueia startService se a Activity estiver transitando em background.
                Timber.d(error, "Skipped DownloadTaskRemovedService start while app is in background")
            }
        }
    }
}
