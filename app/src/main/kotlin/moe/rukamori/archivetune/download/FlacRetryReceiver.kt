package moe.rukamori.archivetune.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Ação "Tentar de novo" da notificação de falhas: reenfileira, de uma vez, todos os downloads
 * FLAC que falharam (cada falha guarda os dados de entrada no outputData do worker).
 */
class FlacRetryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                FlacDownloader.retryAllFailed(app)
            } finally {
                pending.finish()
            }
        }
    }
}
