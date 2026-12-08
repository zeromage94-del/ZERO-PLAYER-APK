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
import moe.rukamori.archivetune.constants.FlacDownloadQualityKey
import moe.rukamori.archivetune.constants.FlacDownloadWifiOnlyKey
import moe.rukamori.archivetune.constants.FlacQuality
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.utils.PreferenceStore
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import java.io.File
import java.io.InputStream

object FlacDownloader {
    /** Tag comum a todos os downloads FLAC: fila, contagem e "Tentar de novo". */
    const val TAG = "flac_download"

    /** Formato pedido explicitamente ao worker (Data key); ausente = FLAC na qualidade das configurações. */
    const val KEY_FORMAT_ID = "formatId"

    /** Tag "song:<id>" em cada pedido: o painel da playlist acompanha cada música pela fila. */
    const val SONG_TAG_PREFIX = "song:"

    /** Saída do worker: bytes gravados, extensão real do arquivo (flac/mp3) e motivo específico de falha. */
    const val OUT_BYTES = "bytes"
    const val OUT_EXT = "ext"
    const val OUT_FAILURE_REASON = "failureReason"

    enum class FlacFailureReason(val userMessage: String) {
        MISSING_INPUT("Dados da faixa incompletos"),
        STORAGE_UNAVAILABLE("Pasta de destino indisponível ou sem permissão"),
        SOURCE_UNAVAILABLE("Faixa não encontrada ou fonte lossless indisponível"),
        NETWORK_ERROR("Erro de rede durante o download"),
        TIMEOUT("Tempo limite excedido ao baixar o stream"),
        INVALID_FORMAT("Arquivo retornado não é áudio válido (HTML/JSON/desconhecido)"),
        CORRUPT_FILE("Arquivo FLAC/MP3 corrompido ou incompleto"),
        WRITE_ERROR("Falha ao gravar arquivo no armazenamento"),
        UNKNOWN("Falha inesperada no download"),
    }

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

    /** Cancela o download de uma única faixa sem apagar arquivos já concluídos. */
    fun cancelTrack(context: Context, songId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("flac_download_$songId")
    }

    /**
     * Confere rapidamente no disco (pasta padrão ou SAF) se a faixa já existe íntegra na qualidade
     * pedida, evitando enfileirar um Worker só para descobrir que o arquivo já estava lá.
     */
    suspend fun hasHealthyLocalFile(
        context: Context,
        title: String,
        artist: String,
        album: String,
        wantsMp3: Boolean,
        safDirectoryManager: SafDirectoryManager? = null,
    ): Boolean {
        val appContext = context.applicationContext
        val treeUriString = appContext.dataStore.getAsync(DownloadLocationUriKey, "")
        val quality = appContext.dataStore.getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name)
            .toEnum(FlacQuality.HI_RES)
        val requestedBits = if (quality == FlacQuality.CD) 16 else 24
        val folderAlbum = folderAlbumName(album, null)
        val treeUri = treeUriString.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        if (treeUri != null) {
            val saf = safDirectoryManager ?: SafDirectoryManager(appContext)
            val albumDir = saf.getOrCreateAlbumDirectory(treeUri, artist, folderAlbum) ?: return false
            val files = albumDir.listFiles()
            val names = files.mapNotNull { it.name }
            val flacMatch = LibraryCheck.findExisting(title, names)?.let { name -> files.firstOrNull { it.name == name } }
            if (flacMatch != null && flacMatch.exists()) {
                val header = readHeaderBytes { appContext.contentResolver.openInputStream(flacMatch.uri) }
                val info = LibraryCheck.parseStreamInfo(header)
                if (LibraryCheck.isHealthy(flacMatch.length(), header) &&
                    LibraryCheck.existingIsAdequate(info, requestedBits, 44100)
                ) return true
            }
            if (wantsMp3) {
                val mp3Match = files.firstOrNull { f -> f.name?.let { LibraryCheck.isMp3Of(title, it) } == true }
                if (mp3Match != null && mp3Match.length() >= LibraryCheck.MIN_AUDIO_BYTES) return true
            }
            return false
        }
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val albumDir = File(File(File(musicDir, "YumaPlayer"), sanitizeFileName(artist)), sanitizeFileName(folderAlbum))
        if (!albumDir.isDirectory) return false
        val files = albumDir.listFiles() ?: return false
        val flacMatch = LibraryCheck.findExisting(title, files.map { it.name })?.let { File(albumDir, it) }
        if (flacMatch != null && flacMatch.exists()) {
            val header = readHeaderBytes { flacMatch.inputStream() }
            val info = LibraryCheck.parseStreamInfo(header)
            if (LibraryCheck.isHealthy(flacMatch.length(), header) &&
                LibraryCheck.existingIsAdequate(info, requestedBits, 44100)
            ) return true
        }
        if (wantsMp3) {
            val mp3Match = files.firstOrNull { LibraryCheck.isMp3Of(title, it.name) }
            if (mp3Match != null && mp3Match.length() >= LibraryCheck.MIN_AUDIO_BYTES) return true
        }
        return false
    }

    data class LocalAudioMatch(
        val uri: Uri,
        val codec: String,
        val bitsPerSample: Int?,
        val sampleRateHz: Int?,
        val sizeBytes: Long,
    )

    /**
     * Local-First playback: localiza um arquivo FLAC ou MP3 íntegro já baixado no aparelho
     * (pasta padrão ou SAF) para tocar imediatamente sem rede (0 ms de latência, funciona offline).
     */
    suspend fun findHealthyLocalAudio(
        context: Context,
        title: String,
        artist: String,
        album: String,
    ): LocalAudioMatch? {
        val appContext = context.applicationContext
        val treeUriString = appContext.dataStore.getAsync(DownloadLocationUriKey, "")
        val folderAlbum = folderAlbumName(album, null)
        val treeUri = treeUriString.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        if (treeUri != null) {
            val saf = SafDirectoryManager(appContext)
            val albumDir = saf.findAlbumDirectory(treeUri, artist, folderAlbum) ?: return null
            val files = albumDir.listFiles()
            val names = files.mapNotNull { it.name }
            val flacMatch = LibraryCheck.findExisting(title, names)?.let { name -> files.firstOrNull { it.name == name } }
            if (flacMatch != null && flacMatch.exists()) {
                val header = readHeaderBytes { appContext.contentResolver.openInputStream(flacMatch.uri) }
                val info = LibraryCheck.parseStreamInfo(header)
                if (LibraryCheck.isHealthy(flacMatch.length(), header) && info != null) {
                    return LocalAudioMatch(flacMatch.uri, "flac", info.bitsPerSample, info.sampleRate, flacMatch.length())
                }
            }
            val mp3Match = files.firstOrNull { f -> f.name?.let { LibraryCheck.isMp3Of(title, it) } == true }
            if (mp3Match != null && mp3Match.exists() && mp3Match.length() >= LibraryCheck.MIN_AUDIO_BYTES) {
                return LocalAudioMatch(mp3Match.uri, "mp3", null, 44100, mp3Match.length())
            }
            return null
        }
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val albumDir = File(File(File(musicDir, "YumaPlayer"), sanitizeFileName(artist)), sanitizeFileName(folderAlbum))
        if (!albumDir.isDirectory) return null
        val files = albumDir.listFiles() ?: return null
        val flacMatch = LibraryCheck.findExisting(title, files.map { it.name })?.let { File(albumDir, it) }
        if (flacMatch != null && flacMatch.exists()) {
            val header = readHeaderBytes { flacMatch.inputStream() }
            val info = LibraryCheck.parseStreamInfo(header)
            if (LibraryCheck.isHealthy(flacMatch.length(), header) && info != null) {
                return LocalAudioMatch(Uri.fromFile(flacMatch), "flac", info.bitsPerSample, info.sampleRate, flacMatch.length())
            }
        }
        val mp3Match = files.firstOrNull { LibraryCheck.isMp3Of(title, it.name) }
        if (mp3Match != null && mp3Match.exists() && mp3Match.length() >= LibraryCheck.MIN_AUDIO_BYTES) {
            return LocalAudioMatch(Uri.fromFile(mp3Match), "mp3", null, 44100, mp3Match.length())
        }
        return null
    }

    private fun readHeaderBytes(open: () -> InputStream?): ByteArray =
        try {
            open()?.use { input ->
                val buf = ByteArray(42)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                buf.copyOf(read)
            } ?: ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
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
                    val files = albumDir.listFiles()
                    val existingFile =
                        albumDir.findFile("${sanitizeFileName(title)}.flac")
                            ?: albumDir.findFile("${sanitizeFileName(title)}.mp3")
                            ?: LibraryCheck.findExisting(title, files.mapNotNull { it.name })?.let { albumDir.findFile(it) }
                            ?: files.firstOrNull { f -> f.name?.let { LibraryCheck.isMp3Of(title, it) } == true }
                    if (existingFile != null && existingFile.exists()) {
                        targetPath = existingFile.uri.path ?: existingFile.name.orEmpty()
                        deleted = existingFile.delete()
                    }
                }
                safDirectoryManager.clearCache()
            } else {
                val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                val yumaDir = File(musicDir, "YumaPlayer")
                val artistDir = File(yumaDir, sanitizeFileName(artist))
                for (albumName in albumNames) {
                    val dir = File(artistDir, sanitizeFileName(albumName))
                    val files = dir.listFiles().orEmpty()
                    val file =
                        File(dir, "${sanitizeFileName(title)}.flac").takeIf { it.exists() }
                            ?: File(dir, "${sanitizeFileName(title)}.mp3").takeIf { it.exists() }
                            ?: LibraryCheck.findExisting(title, files.map { it.name })?.let { File(dir, it) }
                            ?: files.firstOrNull { LibraryCheck.isMp3Of(title, it.name) }
                    if (file != null && file.exists()) {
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
