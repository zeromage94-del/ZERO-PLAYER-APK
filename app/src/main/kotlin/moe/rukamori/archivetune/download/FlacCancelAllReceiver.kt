/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.App
import timber.log.Timber

/** "Cancelar" da notificação do Qobuz: cancela a fila inteira, não só a faixa que está baixando. */
class FlacCancelAllReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        val app = context.applicationContext ?: context
        (App.applicationScopeOrNull() ?: fallbackScope).launch(Dispatchers.IO) {
            try {
                cancelQobuzDownloads(app)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.e(error, "Could not cancel the Qobuz queue")
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object {
        val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
