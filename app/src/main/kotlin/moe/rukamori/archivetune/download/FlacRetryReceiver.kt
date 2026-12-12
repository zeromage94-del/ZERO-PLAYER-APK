package moe.rukamori.archivetune.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
                val wm = WorkManager.getInstance(app)
                val failed =
                    wm.getWorkInfosByTagFlow(FlacDownloader.TAG).first()
                        .filter { it.state == WorkInfo.State.FAILED }
                val nm = NotificationManagerCompat.from(app)
                failed.forEach { info ->
                    val out = info.outputData
                    val songId = out.getString("songId") ?: return@forEach
                    val title = out.getString("title") ?: return@forEach
                    nm.cancel(title.hashCode())
                    // O formato pedido (ex.: MP3 320) volta junto: antes a nova tentativa virava FLAC.
                    val formatId = out.getInt(FlacDownloader.KEY_FORMAT_ID, -1).takeIf { it >= 0 }
                    FlacDownloader.downloadFlac(
                        context = app,
                        songId = songId,
                        title = title,
                        artist = out.getString("artist").orEmpty(),
                        album = out.getString("album").orEmpty(),
                        formatId = formatId,
                        trackNumber = out.getInt(FlacDownloader.KEY_TRACK_NUMBER, 0).takeIf { it > 0 },
                        discNumber = out.getInt(FlacDownloader.KEY_DISC_NUMBER, 0).takeIf { it > 0 },
                    )
                }
                nm.cancel(FlacDownloadWorker.FAILED_SUMMARY_ID)
            } finally {
                pending.finish()
            }
        }
    }
}
