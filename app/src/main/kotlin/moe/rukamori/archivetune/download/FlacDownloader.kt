package moe.rukamori.archivetune.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.constants.FlacDownloadChargingOnlyKey
import moe.rukamori.archivetune.constants.FlacDownloadWifiOnlyKey
import moe.rukamori.archivetune.utils.PreferenceStore
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import java.io.File

object FlacDownloader {
    /** Tag comum a todos os downloads FLAC: fila, contagem e "Tentar de novo". */
    const val TAG = "flac_download"

    /** Formato pedido explicitamente ao worker (Data key); ausente = FLAC na qualidade das configurações. */
    const val KEY_FORMAT_ID = "formatId"

    /** Tag "song:<id>" em cada pedido: o painel da playlist acompanha cada música pela fila. */
    const val SONG_TAG_PREFIX = "song:"

    /** Saída do worker: bytes gravados e extensão real do arquivo (flac/mp3). */
    const val OUT_BYTES = "bytes"
    const val OUT_EXT = "ext"

    /** format_id do Qobuz para MP3 320 kbps — o arquivo que o próprio Qobuz entrega, sem conversão. */
    const val FORMAT_MP3_320 = 5

    /**
     * Nome da pasta do álbum. O player nem sempre sabe o álbum na hora de pedir o download
     * (vinha vazio e virava a pasta "untitled"); aí vale o álbum salvo na biblioteca, e só sem
     * nenhum dos dois a faixa vai para "Singles".
     */
    fun folderAlbumName(album: String, libraryAlbum: String?): String =
        album.ifBlank { libraryAlbum.orEmpty() }.ifBlank { "Singles" }

    fun downloadFlac(
        context: Context,
        songId: String,
        title: String,
        artist: String,
        album: String,
        formatId: Int? = null,
    ) {
        val data =
            Data.Builder()
                .putString("songId", songId)
                .putString("title", title)
                .putString("artist", artist)
                .putString("album", album)
                .apply { if (formatId != null) putInt(KEY_FORMAT_ID, formatId) }
                .build()

        // Preferências do usuário: só no Wi-Fi e/ou só carregando (cache em memória, sem travar a tela)
        val wifiOnly = PreferenceStore.get(FlacDownloadWifiOnlyKey) ?: false
        val chargingOnly = PreferenceStore.get(FlacDownloadChargingOnlyKey) ?: false
        val constraints =
            Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresCharging(chargingOnly)
                .build()

        val request =
            OneTimeWorkRequestBuilder<FlacDownloadWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .addTag(TAG)
                .addTag(SONG_TAG_PREFIX + songId)
                .build()

        WorkManager.getInstance(context).enqueueUniqueWork("flac_download_$songId", ExistingWorkPolicy.KEEP, request)
    }

    fun deleteFlac(
        context: Context,
        songId: String,
        title: String,
        artist: String,
        album: String,
    ) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork("flac_download_$songId")
        workManager.pruneWork()

        CoroutineScope(Dispatchers.IO).launch {
            val treeUriString = context.dataStore.getAsync(DownloadLocationUriKey, "")
            var deleted = false
            var targetPath = ""
            val libraryAlbum = runCatching {
                EntryPointAccessors.fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
                    .database().song(songId).first()?.song?.albumName
            }.getOrNull()
            // Pasta atual e a antiga (álbum vazio → "untitled"), para apagar downloads de versões anteriores.
            val albumNames = listOf(folderAlbumName(album, libraryAlbum), album).distinct()
            if (treeUriString.isNotEmpty()) {
                val treeUri = Uri.parse(treeUriString)
                val safDirectoryManager = SafDirectoryManager(context)
                for (albumName in albumNames) {
                    if (deleted) break
                    val albumDir = safDirectoryManager.getOrCreateAlbumDirectory(treeUri, artist, albumName) ?: continue
                    val fileName = "${sanitizeFileName(title)}.flac"
                    val existingFile = albumDir.findFile(fileName)
                    if (existingFile != null && existingFile.exists()) {
                        targetPath = existingFile.uri.path ?: fileName
                        deleted = existingFile.delete()
                    }
                }
                safDirectoryManager.clearCache()
            } else {
                val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                val yumaDir = File(musicDir, "YumaPlayer")
                val artistDir = File(yumaDir, sanitizeFileName(artist))
                for (albumName in albumNames) {
                    val file = File(File(artistDir, sanitizeFileName(albumName)), "${sanitizeFileName(title)}.flac")
                    if (file.exists()) {
                        targetPath = file.absolutePath
                        deleted = file.delete()
                        break
                    }
                }
            }
            if (deleted) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(moe.rukamori.archivetune.R.string.flac_download_deleted, targetPath), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
