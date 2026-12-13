/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import kotlin.math.abs

/** Um FLAC/MP3 das pastas do próprio app (Music/ZeroPlayer e a antiga Music/YumaPlayer). */
data class CleanupFile(
    /** Pasta do álbum, terminada em "/". */
    val folder: String,
    val name: String,
    val size: Long,
    val uri: Uri,
    /** Duração que o Android leu do arquivo; null quando ele não sabe. */
    val seconds: Double?,
    /** Só preenchido na busca por cópias. */
    val info: LibraryCheck.FlacInfo? = null,
    val healthy: Boolean = false,
) {
    val stem: String get() = name.substringBeforeLast('.')
    val isFlac: Boolean get() = name.endsWith(".flac", ignoreCase = true)
}

data class InferiorCopies(
    val keep: CleanupFile,
    val extras: List<CleanupFile>,
)

/** Decide, sem Android, quais cópias podem ser apagadas. */
object DownloadCleanupPlanner {
    private const val LENGTH_TOLERANCE_SECONDS = 2.0

    /**
     * Cópias da mesma faixa na mesma pasta de álbum. Fica a melhor: FLAC antes de MP3, mais bits, maior taxa e,
     * entre iguais, o nome mais curto (sem o "(1)"). Na dúvida (arquivo ilegível, duração desconhecida ou
     * diferente) o arquivo não entra na lista.
     */
    fun inferiorCopies(files: List<CleanupFile>): List<InferiorCopies> {
        val byPath = files.filter { it.healthy }.associateBy { it.folder + it.name }
        return LibraryCheck.duplicateGroups(byPath.keys).mapNotNull { paths ->
            val group = paths.mapNotNull(byPath::get)
            val best = group.maxWithOrNull(Quality) ?: return@mapNotNull null
            val extras =
                group.filter { it !== best && LibraryCheck.sameTrack(best.stem, it.stem) && sameLength(best, it) }
            if (extras.isEmpty()) null else InferiorCopies(best, extras)
        }
    }

    private val Quality =
        compareBy<CleanupFile>(
            { it.isFlac },
            { it.info?.bitsPerSample ?: 0 },
            { it.info?.sampleRate ?: 0 },
            { -it.name.length },
        )

    private fun sameLength(
        a: CleanupFile,
        b: CleanupFile,
    ): Boolean {
        val first = a.length() ?: return false
        val second = b.length() ?: return false
        return abs(first - second) <= LENGTH_TOLERANCE_SECONDS
    }

    private fun CleanupFile.length(): Double? = (info?.seconds ?: seconds)?.takeIf { it > 0 }
}

/** Procura e apaga arquivos baixados. Só olha as pastas do app: numa pasta escolhida pode haver música de fora. */
class DownloadCleaner(
    context: Context,
) {
    private val app = context.applicationContext

    suspend fun allFiles(): List<CleanupFile> = withContext(Dispatchers.IO) { list() }

    suspend fun inferiorCopies(): List<InferiorCopies> =
        withContext(Dispatchers.IO) {
            val files = list()
            // Ler o cabeçalho custa: só de quem divide o nome com outro arquivo da pasta.
            val shared = LibraryCheck.duplicateGroups(files.map { it.folder + it.name }).flatten().toSet()
            DownloadCleanupPlanner.inferiorCopies(
                files.filter { it.folder + it.name in shared }.map(::withQuality),
            )
        }

    /** Apaga o que o Android deixa sem perguntar. Devolve os que continuam no aparelho. */
    suspend fun delete(files: List<CleanupFile>): List<CleanupFile> =
        withContext(Dispatchers.IO) {
            files.forEach { file ->
                // Arquivo de outra instalação do app: o Android recusa aqui e pede a confirmação do usuário depois.
                runCatching { deleteNow(file) }
                    .onFailure { if (it !is SecurityException) Timber.tag(TAG).w(it, "Could not delete %s", file.name) }
            }
            remaining(files)
        }

    suspend fun remaining(files: List<CleanupFile>): List<CleanupFile> =
        withContext(Dispatchers.IO) {
            val present = list().mapTo(HashSet()) { it.uri.toString() }
            files.filter { it.uri.toString() in present }
        }

    /** Pedido do próprio Android para apagar arquivos que não são desta instalação (Android 11+). */
    fun systemRequest(files: List<CleanupFile>): IntentSender? {
        if (files.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return MediaStore.createDeleteRequest(app.contentResolver, files.take(MAX_PER_REQUEST).map { it.uri }).intentSender
    }

    private fun deleteNow(file: CleanupFile) {
        if (file.uri.scheme == "file") {
            val path = file.uri.path ?: return
            if (File(path).delete()) MediaScannerConnection.scanFile(app, arrayOf(path), null, null)
        } else {
            app.contentResolver.delete(file.uri, null, null)
        }
    }

    private fun withQuality(file: CleanupFile): CleanupFile {
        val header =
            DownloadStorage.readHeader(AudioEntry(file.name, file.size, file.uri) { app.contentResolver.openInputStream(file.uri) })
        return if (file.isFlac) {
            file.copy(info = LibraryCheck.parseStreamInfo(header), healthy = LibraryCheck.isHealthy(file.size, header))
        } else {
            file.copy(healthy = header.isNotEmpty() && file.size >= LibraryCheck.MIN_AUDIO_BYTES)
        }
    }

    private fun list(): List<CleanupFile> =
        Roots
            .flatMap { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listMediaStore(it) else listFiles(it) }
            .filter { file -> Extensions.any { file.name.endsWith(it, ignoreCase = true) } && REVIEW_FOLDER !in file.folder }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun listMediaStore(root: String): List<CleanupFile> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val out = ArrayList<CleanupFile>()
        app.contentResolver.query(
            collection,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DURATION,
            ),
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("${Environment.DIRECTORY_MUSIC}/$root/%"),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                out +=
                    CleanupFile(
                        folder = c.getString(3) ?: continue,
                        name = c.getString(1) ?: continue,
                        size = c.getLong(2),
                        uri = ContentUris.withAppendedId(collection, c.getLong(0)),
                        seconds = c.getLong(4).takeIf { it > 0 }?.let { it / 1000.0 },
                    )
            }
        }
        return out
    }

    @Suppress("DEPRECATION")
    private fun listFiles(root: String): List<CleanupFile> {
        val music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        return File(music, root).walkTopDown().filter { it.isFile }.map { file ->
            CleanupFile(
                folder = file.parentFile?.relativeTo(music)?.invariantSeparatorsPath.orEmpty() + "/",
                name = file.name,
                size = file.length(),
                uri = Uri.fromFile(file),
                seconds = null,
            )
        }.toList()
    }

    private companion object {
        const val TAG = "DownloadCleanup"

        /** Teto do Android por pedido; o que passar disso fica para o próximo toque. */
        const val MAX_PER_REQUEST = 2_000
        const val REVIEW_FOLDER = "_Revisar (Zero Player)"
        val Roots = listOf(DownloadStorage.ROOT_DIR, DownloadStorage.LEGACY_ROOT_DIR)
        val Extensions = listOf(".flac", ".mp3")
    }
}
