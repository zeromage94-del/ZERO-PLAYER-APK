package moe.rukamori.archivetune.download

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Exportar para pasta" em escopo de app: sair da tela Downloads não interrompe a cópia. O progresso
 * fica num StateFlow (a tela só observa) e numa notificação. Exporta os downloads do YouTube Music
 * (Opus/AAC do cache) e os arquivos FLAC/MP3 do Qobuz, sem converter nada.
 */
@Singleton
class DownloadExportManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadUtil: DownloadUtil,
    private val database: MusicDatabase,
) {
    data class Progress(val done: Int, val total: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    /** false = já tem uma exportação rodando. */
    @Synchronized
    fun start(treeUri: Uri): Boolean {
        if (_progress.value != null) return false
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val youtubeIds = downloadUtil.completedDownloadIds.value
        _progress.value = Progress(0, youtubeIds.size)
        scope.launch {
            try {
                val qobuzEntries = qobuzFiles()
                val total = youtubeIds.size + qobuzEntries.size
                if (total == 0) {
                    toast(context.getString(R.string.export_downloads_none))
                    return@launch
                }
                update(0, total)
                val yt = DownloadExporter.export(context, downloadUtil, database, treeUri, youtubeIds) { done, _ ->
                    update(done, total)
                }
                val local = DownloadExporter.exportLocalFiles(context, treeUri, qobuzEntries) { done, _ ->
                    update(youtubeIds.size + done, total)
                }
                val message = context.getString(
                    R.string.export_downloads_done,
                    yt.exported + local.exported,
                    yt.alreadyThere + local.alreadyThere,
                    yt.incomplete + local.incomplete,
                )
                toast(message)
                notifyDone(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Falha na exportação de downloads")
                toast("Falha ao exportar downloads")
            } finally {
                _progress.value = null
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            }
        }
        return true
    }

    private suspend fun qobuzFiles(): List<AudioEntry> {
        val tree = context.dataStore.getAsync(DownloadLocationUriKey, "").takeIf { it.isNotEmpty() }?.let(Uri::parse)
        if (tree == null) return DownloadStorage.defaultRootEntries(context)
        val root = DocumentFile.fromTreeUri(context, tree) ?: return emptyList()
        val out = ArrayList<AudioEntry>()
        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 4) return
            for (child in dir.listFiles()) {
                val name = child.name ?: continue
                when {
                    child.isDirectory -> walk(child, depth + 1)
                    name.endsWith(".flac", true) || name.endsWith(".mp3", true) ->
                        out += AudioEntry(name, child.length(), child.uri) { context.contentResolver.openInputStream(child.uri) }
                }
            }
        }
        runCatching { walk(root, 0) }
        return out
    }

    private var lastNotifyMs = 0L

    private fun update(done: Int, total: Int) {
        _progress.value = Progress(done, total)
        val now = System.currentTimeMillis()
        if (done < total && now - lastNotifyMs < 500L) return
        lastNotifyMs = now
        notifyProgress(done, total)
    }

    @SuppressLint("MissingPermission")
    private fun notifyProgress(done: Int, total: Int) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        ensureChannel()
        nm.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                .setContentTitle(context.getString(R.string.export_downloads))
                .setContentText("$done/$total")
                .setProgress(total, done, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    private fun notifyDone(message: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        ensureChannel()
        nm.notify(
            NOTIFICATION_DONE_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                .setContentTitle(context.getString(R.string.export_downloads))
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.downloading), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private suspend fun toast(message: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val CHANNEL_ID = "download"
        const val NOTIFICATION_ID = 0x5A_E0F1
        const val NOTIFICATION_DONE_ID = 0x5A_E0F2
    }
}
