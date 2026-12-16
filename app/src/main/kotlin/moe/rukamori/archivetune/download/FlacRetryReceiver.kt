package moe.rukamori.archivetune.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.App
import timber.log.Timber

/**
 * Ação "Tentar de novo" da notificação de falhas: reenfileira, de uma vez, todos os downloads
 * FLAC que falharam (cada falha guarda os dados de entrada no outputData do worker).
 */
class FlacRetryReceiver internal constructor(
    private val scopeProvider: () -> CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val retryAction: suspend (Context) -> Unit,
) : BroadcastReceiver() {
    constructor() : this(
        scopeProvider = { defaultScope() },
        dispatcher = Dispatchers.IO,
        retryAction = { app -> FlacDownloader.retryAllFailed(app) },
    )

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext ?: context
        scopeProvider().launch(dispatcher) {
            try {
                retryAction(app)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.e(error, "Could not retry failed Qobuz downloads")
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal fun defaultScope(): CoroutineScope =
            App.applicationScopeOrNull() ?: fallbackScope
    }
}
