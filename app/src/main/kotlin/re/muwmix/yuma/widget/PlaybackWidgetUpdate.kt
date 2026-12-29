/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.suspendCancellableCoroutine
import re.muwmix.yuma.playback.MusicService
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Mostra a música atual num widget recém-adicionado: aguarda o vínculo/desvínculo do
 * [MusicService] (ou retorno imediato caso o serviço não esteja em execução) para uso seguro com
 * [android.content.BroadcastReceiver.goAsync] e timeout.
 */
internal suspend fun requestPlaybackWidgetUpdateSuspend(context: Context) {
    val appContext = context.applicationContext ?: context
    suspendCancellableCoroutine { cont ->
        val completed = AtomicBoolean(false)
        fun finishOnce() {
            if (completed.compareAndSet(false, true) && cont.isActive) {
                cont.resume(Unit)
            }
        }
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    binder: IBinder?,
                ) {
                    try {
                        (binder as? MusicService.MusicBinder)?.service?.updateWidgetImmediate()
                    } finally {
                        runCatching { appContext.unbindService(this) }
                        finishOnce()
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    finishOnce()
                }

                override fun onNullBinding(name: ComponentName?) {
                    runCatching { appContext.unbindService(this) }
                    finishOnce()
                }

                override fun onBindingDied(name: ComponentName?) {
                    runCatching { appContext.unbindService(this) }
                    finishOnce()
                }
            }
        cont.invokeOnCancellation {
            runCatching { appContext.unbindService(connection) }
        }
        val found =
            runCatching {
                appContext.bindService(Intent(appContext, MusicService::class.java), connection, 0)
            }.getOrDefault(false)
        if (!found) {
            runCatching { appContext.unbindService(connection) }
            finishOnce()
        }
    }
}
