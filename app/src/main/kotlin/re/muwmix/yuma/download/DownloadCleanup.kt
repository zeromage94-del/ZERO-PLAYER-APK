/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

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
    /** Título e artista das tags (MediaStore); só na busca de cópias entre pastas. */
    val title: String? = null,
    val artist: String? = null,
) {
    val stem: String get() = name.substringBeforeLast('.')
    val isFlac: Boolean get() = name.endsWith(".flac", ignoreCase = true)
    val isLossless: Boolean get() = isFlac || name.endsWith(".wav", ignoreCase = true)
}

data class InferiorCopies(
    val keep: CleanupFile,
    val extras: List<CleanupFile>,
)

/** Decide, sem Android, quais cópias podem ser apagadas. */
object DownloadCleanupPlanner {
    private const val LENGTH_TOLERANCE_SECONDS = 2.0

    /** Pastas do app, a atual primeiro. Download/Zeroplayer: a pasta escolhida pelas versões antigas. */
    val AppRoots = listOf("Music/ZeroPlayer/", "Music/YumaPlayer/", "Download/Zeroplayer/")

    /**
     * Pasta do álbum sem a raiz do app: "Music/ZeroPlayer/America/America/" e
     * "Download/Zeroplayer/America/America/" são o mesmo álbum baixado duas vezes.
     */
    fun albumPath(folder: String): String =
        AppRoots.firstOrNull { folder.startsWith(it, ignoreCase = true) }?.let { folder.substring(it.length) } ?: folder

    private fun isInCurrentRoot(file: CleanupFile): Boolean = file.folder.startsWith(AppRoots.first(), ignoreCase = true)

    /** Chave de cópia: a mesma faixa no mesmo álbum, em qualquer uma das pastas do app. */
    fun copyKey(file: CleanupFile): String = LibraryCheck.duplicateKey(albumPath(file.folder) + file.name)

    /**
     * Cópias da mesma faixa na mesma pasta de álbum, também entre as pastas do app (a mesma faixa em
     * Music/ZeroPlayer e em Download/Zeroplayer). Fica UMA: a mais longa (download cortado perde; até 2 s de
     * diferença conta como a mesma duração), depois FLAC antes de MP3, mais bits, maior taxa, entre iguais a
     * da pasta atual e por fim o nome mais curto (sem o "(1)"). Arquivo ilegível não entra na lista.
     */
    fun inferiorCopies(files: List<CleanupFile>): List<InferiorCopies> =
        files.filter { it.healthy }.groupBy(::copyKey).values.filter { it.size > 1 }.mapNotNull { group ->
            val best = group.maxWithOrNull(LongestThenQuality) ?: return@mapNotNull null
            val extras =
                group.filter { it !== best && LibraryCheck.sameTrack(best.stem, it.stem) }
            if (extras.isEmpty()) null else InferiorCopies(best, extras)
        }

    /**
     * Cópias da mesma faixa em QUALQUER pasta (Arquivos locais): mesmo título, versão e artista principal nas
     * tags. Fica UMA: a mais longa (até 2 s de diferença conta como igual), depois sem perdas antes de com
     * perdas, mais bits, maior taxa, maior arquivo e, entre iguais, o nome mais curto. Sem tags ou ilegível:
     * não entra.
     */
    fun crossFolderCopies(files: List<CleanupFile>): List<InferiorCopies> =
        files
            .filter { it.healthy }
            .groupBy { file -> LibraryCheck.trackIdentity(file.title ?: file.stem, file.artist.orEmpty()) }
            .filterKeys { it != null }
            .values
            .filter { it.size > 1 }
            .mapNotNull { group ->
                val best = group.maxWithOrNull(longestThen(CrossFolderQuality)) ?: return@mapNotNull null
                val extras = group.filter { it !== best && it.uri != best.uri }
                if (extras.isEmpty()) null else InferiorCopies(best, extras)
            }

    private val CrossFolderQuality =
        compareBy<CleanupFile>(
            { it.isLossless },
            { it.info?.bitsPerSample ?: 0 },
            { it.info?.sampleRate ?: 0 },
            { it.size },
            { -it.name.length },
        )

    /** Duração primeiro (com tolerância), depois [quality]. Duração desconhecida conta como a menor. */
    private fun longestThen(quality: Comparator<CleanupFile>) =
        Comparator<CleanupFile> { a, b ->
            val first = a.length() ?: 0.0
            val second = b.length() ?: 0.0
            if (abs(first - second) > LENGTH_TOLERANCE_SECONDS) first.compareTo(second) else quality.compare(a, b)
        }

    private val LongestThenQuality by lazy { longestThen(Quality) }

    /**
     * Gravações ao vivo/acústicas nas pastas do app: o usuário quer só a original de estúdio. Sai mesmo
     * sem a original baixada. Arquivo ilegível também sai (não toca de qualquer jeito).
     */
    fun liveOrAcousticVersions(files: List<CleanupFile>): List<CleanupFile> =
        files.filter { file ->
            LibraryCheck.isLiveOrAcoustic(file.stem, albumPath(file.folder).trimEnd('/').substringAfterLast('/'))
        }

    private val Quality =
        compareBy<CleanupFile>(
            { it.isFlac },
            { it.info?.bitsPerSample ?: 0 },
            { it.info?.sampleRate ?: 0 },
            { isInCurrentRoot(it) },
            { -it.name.length },
        )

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
            // Ler o cabeçalho custa: só de quem divide o nome da pasta OU a identidade (título + artista) entre álbuns.
            val sharedByFolder = files.groupBy(DownloadCleanupPlanner::copyKey).values.filter { it.size > 1 }.flatten()
            val sharedAcrossAlbums =
                files
                    .groupBy { LibraryCheck.trackIdentity(it.title ?: it.stem, it.artist.orEmpty()) }
                    .filter { (key, group) -> key != null && group.size > 1 }
                    .values
                    .flatten()
            val candidates = (sharedByFolder + sharedAcrossAlbums).distinctBy { it.uri.toString() }.map(::withQuality)
            val sameFolder = DownloadCleanupPlanner.inferiorCopies(candidates)
            val crossFolder = DownloadCleanupPlanner.crossFolderCopies(candidates)
            val seenExtras = HashSet<String>()
            (sameFolder + crossFolder).mapNotNull { group ->
                val freshExtras = group.extras.filter { seenExtras.add(it.uri.toString()) }
                if (freshExtras.isEmpty()) null else InferiorCopies(group.keep, freshExtras)
            }
        }

    /** Faixas ao vivo/acústicas das pastas do app (não olha música de fora do app). */
    suspend fun liveOrAcousticVersions(): List<CleanupFile> =
        withContext(Dispatchers.IO) { DownloadCleanupPlanner.liveOrAcousticVersions(list()) }

    /** Cópias repetidas entre todas as pastas de música do aparelho (tela Arquivos locais). */
    suspend fun localDuplicates(): List<InferiorCopies> =
        withContext(Dispatchers.IO) {
            val files = listAllMusic()
            // Ler o cabeçalho custa: só de quem divide título e artista com outro arquivo.
            val shared =
                files
                    .groupBy { LibraryCheck.trackIdentity(it.title ?: it.stem, it.artist.orEmpty()) }
                    .filter { (key, group) -> key != null && group.size > 1 }
                    .values
                    .flatten()
            DownloadCleanupPlanner.crossFolderCopies(shared.map(::withQuality))
        }

    /** Apaga o que o Android deixa sem perguntar. Devolve os que continuam no aparelho. */
    suspend fun delete(
        files: List<CleanupFile>,
        allFolders: Boolean = false,
    ): List<CleanupFile> =
        withContext(Dispatchers.IO) {
            files.forEach { file ->
                // Arquivo de outra instalação do app: o Android recusa aqui e pede a confirmação do usuário depois.
                runCatching { deleteNow(file) }
                    .onFailure { if (it !is SecurityException) Timber.tag(TAG).w(it, "Could not delete %s", file.name) }
            }
            remaining(files, allFolders)
        }

    suspend fun remaining(
        files: List<CleanupFile>,
        allFolders: Boolean = false,
    ): List<CleanupFile> =
        withContext(Dispatchers.IO) {
            val present = (if (allFolders) listAllMusic() else list()).mapTo(HashSet()) { it.uri.toString() }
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

    /** Todas as músicas que o Android indexou (qualquer pasta), com título e artista das tags. */
    private fun listAllMusic(): List<CleanupFile> {
        val collection =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
        val out = ArrayList<CleanupFile>()
        @Suppress("DEPRECATION")
        val folderColumn =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        app.contentResolver.query(
            collection,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                folderColumn,
                MediaStore.Audio.AudioColumns.DURATION,
                MediaStore.Audio.AudioColumns.TITLE,
                MediaStore.Audio.AudioColumns.ARTIST,
            ),
            "${MediaStore.Audio.AudioColumns.IS_MUSIC} != 0",
            null,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val rawFolder = c.getString(3) ?: continue
                val folder =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) rawFolder else rawFolder.substringBeforeLast('/') + "/"
                if (REVIEW_FOLDER in folder || LocalExtensions.none { name.endsWith(it, ignoreCase = true) }) continue
                out +=
                    CleanupFile(
                        folder = folder,
                        name = name,
                        size = c.getLong(2),
                        uri = ContentUris.withAppendedId(collection, c.getLong(0)),
                        seconds = c.getLong(4).takeIf { it > 0 }?.let { it / 1000.0 },
                        title = c.getString(5)?.takeIf { it.isNotBlank() },
                        artist = c.getString(6)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING },
                    )
            }
        }
        return out
    }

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
            arrayOf("$root%"),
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
        val storage = Environment.getExternalStorageDirectory()
        return File(storage, root).walkTopDown().filter { it.isFile }.map { file ->
            CleanupFile(
                folder = file.parentFile?.relativeTo(storage)?.invariantSeparatorsPath.orEmpty() + "/",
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
        val Roots = DownloadCleanupPlanner.AppRoots
        val Extensions = listOf(".flac", ".mp3")
        val LocalExtensions = listOf(".flac", ".mp3", ".m4a", ".opus", ".ogg", ".wav", ".aac")
    }
}
