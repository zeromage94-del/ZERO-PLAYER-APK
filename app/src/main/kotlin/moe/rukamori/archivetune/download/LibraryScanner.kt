package moe.rukamori.archivetune.download

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/** Uma faixa FLAC encontrada na pasta de downloads. */
data class ScannedTrack(
    val path: String,
    val size: Long,
    val problem: LibraryCheck.Problem,
    val info: LibraryCheck.FlacInfo?,
    internal val file: File? = null,
    internal val doc: DocumentFile? = null,
    internal val parent: DocumentFile? = null,
)

/** Resultado detalhado da quarentena: movidos diretamente, copiados aguardando exclusão do original e falhas. */
data class QuarantineResult(
    val moved: Int = 0,
    val copiedPendingDelete: Int = 0,
    val failed: Int = 0,
    val pendingDeleteUris: List<Uri> = emptyList(),
) {
    val totalHandled: Int get() = moved + copiedPendingDelete
    val hasPendingSystemDelete: Boolean get() = pendingDeleteUris.isNotEmpty()
}

internal data class CopiedReviewFile(
    val rollback: () -> Unit,
)

internal sealed interface OriginalDeleteResult {
    data object Deleted : OriginalDeleteResult
    data class PendingSystemDelete(val uri: Uri) : OriginalDeleteResult
    data object Failed : OriginalDeleteResult
}

internal interface LocalQuarantineOps {
    fun rename(source: File, dest: File): Boolean
    fun copyToReview(source: File, reviewDir: File, targetFileName: String, expectedSize: Long): CopiedReviewFile?
    fun deleteOriginal(source: File): OriginalDeleteResult
    fun createDeleteRequest(uris: List<Uri>): IntentSender?
}

private class AndroidLocalQuarantineOps(
    private val context: Context,
    private val reviewFolder: String,
) : LocalQuarantineOps {
    override fun rename(source: File, dest: File): Boolean = runCatching { source.renameTo(dest) }.getOrDefault(false)

    override fun copyToReview(
        source: File,
        reviewDir: File,
        targetFileName: String,
        expectedSize: Long,
    ): CopiedReviewFile? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            copyViaMediaStore(source, targetFileName, expectedSize)?.let { return it }
        }
        return copyViaFile(source, reviewDir, targetFileName, expectedSize)
    }

    private fun copyViaMediaStore(
        source: File,
        targetFileName: String,
        expectedSize: Long,
    ): CopiedReviewFile? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relativePath = "${Environment.DIRECTORY_MUSIC}/${DownloadStorage.ROOT_DIR}/$reviewFolder/"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, targetFileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/flac")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val destUri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        val ok = runCatching {
            val input = openSourceInput(source) ?: return@runCatching false
            val out = resolver.openOutputStream(destUri, "w") ?: return@runCatching false
            val copied = input.use { src -> out.use { dst -> src.copyTo(dst) } }
            if (copied != expectedSize) {
                Timber.tag(TAG).w("Quarantine copy size mismatch for %s: expected=%d copied=%d", source.name, expectedSize, copied)
                return@runCatching false
            }
            resolver.update(
                destUri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null,
            )
            true
        }.getOrDefault(false)

        if (!ok) {
            runCatching { resolver.delete(destUri, null, null) }
            return null
        }
        return CopiedReviewFile(rollback = { runCatching { resolver.delete(destUri, null, null) } })
    }

    private fun copyViaFile(
        source: File,
        reviewDir: File,
        targetFileName: String,
        expectedSize: Long,
    ): CopiedReviewFile? {
        runCatching { reviewDir.mkdirs() }
        val dest = File(reviewDir, targetFileName)
        val ok = runCatching {
            val input = openSourceInput(source) ?: return@runCatching false
            val copied = input.use { src -> FileOutputStream(dest).use { dst -> src.copyTo(dst) } }
            copied == expectedSize && dest.exists() && dest.length() == expectedSize
        }.getOrDefault(false)
        if (!ok) {
            runCatching { dest.delete() }
            return null
        }
        runCatching { MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("audio/flac"), null) }
        return CopiedReviewFile(rollback = { runCatching { dest.delete() } })
    }

    private fun openSourceInput(source: File): InputStream? {
        runCatching { source.inputStream() }.getOrNull()?.let { return it }
        val mediaUri = findMediaStoreUri(source) ?: return null
        return runCatching { context.contentResolver.openInputStream(mediaUri) }.getOrNull()
    }

    override fun deleteOriginal(source: File): OriginalDeleteResult {
        if (!source.exists()) return OriginalDeleteResult.Deleted
        if (runCatching { source.delete() }.getOrDefault(false) || !source.exists()) {
            runCatching { MediaScannerConnection.scanFile(context, arrayOf(source.absolutePath), null, null) }
            return OriginalDeleteResult.Deleted
        }
        val mediaUri = findMediaStoreUri(source) ?: return OriginalDeleteResult.Failed
        val deletedByResolver = runCatching {
            context.contentResolver.delete(mediaUri, null, null) > 0
        }.getOrDefault(false)
        if (deletedByResolver) return OriginalDeleteResult.Deleted
        return OriginalDeleteResult.PendingSystemDelete(mediaUri)
    }

    override fun createDeleteRequest(uris: List<Uri>): IntentSender? {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return MediaStore.createDeleteRequest(
            context.contentResolver,
            uris.distinct().take(MAX_PER_REQUEST),
        ).intentSender
    }

    private fun findMediaStoreUri(source: File): Uri? {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val parent = source.parentFile
            val relPath = runCatching {
                if (parent != null && parent.canonicalPath.startsWith(musicDir.canonicalPath)) {
                    val sub = parent.relativeTo(musicDir).invariantSeparatorsPath
                    if (sub.isEmpty()) "${Environment.DIRECTORY_MUSIC}/" else "${Environment.DIRECTORY_MUSIC}/$sub/"
                } else {
                    null
                }
            }.getOrNull()

            if (relPath != null) {
                runCatching {
                    context.contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf(source.name, relPath),
                        null,
                    )?.use { c ->
                        while (c.moveToNext()) {
                            if (c.getString(1).equals(relPath, ignoreCase = true)) {
                                return ContentUris.withAppendedId(collection, c.getLong(0))
                            }
                        }
                    }
                }
            }
        }
        @Suppress("DEPRECATION")
        return runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(source.absolutePath),
                null,
            )?.use { c ->
                if (c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)) else null
            }
        }.getOrNull()
    }

    private companion object {
        const val TAG = "LibraryScanner"
        const val MAX_PER_REQUEST = 2_000
    }
}

data class DuplicateDecision(
    val keep: ScannedTrack,
    val extras: List<ScannedTrack>,
    val reason: String,
) {
    val reclaimBytes: Long get() = extras.sumOf { it.size.coerceAtLeast(0L) }
}

data class LibraryReport(
    val tracks: List<ScannedTrack>,
    val duplicates: List<List<ScannedTrack>>,
    val broken: List<ScannedTrack>,
    /** Preenchido só na verificação espectral: FLAC com corte típico de MP3/AAC convertido. */
    val suspicious: List<Pair<ScannedTrack, LibraryCheck.Spectral>> = emptyList(),
    val spectralChecked: Int = 0,
) {
    val qualitySummary: Map<String, Int>
        get() = tracks.mapNotNull { it.info?.label }.groupingBy { it }.eachCount()
            .toList().sortedByDescending { it.second }.toMap()

    /** Plano explícito de deduplicação: preserva sempre o melhor FLAC válido e nunca remove a única cópia. */
    val duplicateDecisions: List<DuplicateDecision>
        get() = duplicates.mapNotNull { group ->
            if (group.size < 2) return@mapNotNull null
            val best = group.maxWith(
                compareBy<ScannedTrack>(
                    { it.problem == LibraryCheck.Problem.OK },
                    { it.info?.bitsPerSample ?: 0 },
                    { it.info?.sampleRate ?: 0 },
                    { it.size },
                ),
            )
            val extras = group.filter { it !== best }
            if (extras.isEmpty()) return@mapNotNull null
            val reason = when {
                best.problem == LibraryCheck.Problem.OK && extras.any { it.problem != LibraryCheck.Problem.OK } ->
                    "Preserva FLAC íntegro"
                best.info != null && extras.any { (it.info?.bitsPerSample ?: 0) < best.info.bitsPerSample || (it.info?.sampleRate ?: 0) < best.info.sampleRate } ->
                    "Preserva maior resolução (${best.info.label})"
                else ->
                    "Mesma gravação e versão na mesma pasta"
            }
            DuplicateDecision(keep = best, extras = extras, reason = reason)
        }

    val reclaimableBytes: Long
        get() = toReview.sumOf { it.size.coerceAtLeast(0L) }

    /** Itens sugeridos para revisão: arquivos quebrados + cópias extras (mantém o melhor de cada grupo). */
    val toReview: List<ScannedTrack>
        get() = (broken + duplicateDecisions.flatMap { it.extras } + suspicious.map { it.first }).distinctBy { it.path }
}

/**
 * Verificação da biblioteca baixada: duplicatas, arquivos vazios/corrompidos e resumo de qualidade.
 * Nunca apaga nada: o que for marcado vai para a pasta "_Revisar (Zero Player)".
 */
class LibraryScanner internal constructor(
    private val context: Context,
    private val treeUriProvider: suspend () -> String,
    private val reviewRootDirProvider: () -> File,
    private val localOps: LocalQuarantineOps,
) {
    private val reviewFolder = REVIEW_FOLDER

    constructor(context: Context) : this(
        context = context,
        treeUriProvider = { context.dataStore.getAsync(DownloadLocationUriKey, "") },
        reviewRootDirProvider = {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), DownloadStorage.ROOT_DIR)
        },
        localOps = AndroidLocalQuarantineOps(context.applicationContext, REVIEW_FOLDER),
    )

    companion object {
        internal const val REVIEW_FOLDER = "_Revisar (Zero Player)"
    }

    suspend fun scan(): LibraryReport = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<ScannedTrack>()
        val tree = treeUriProvider()
        if (tree.isNotEmpty()) {
            DocumentFile.fromTreeUri(context, Uri.parse(tree))?.let { walkDoc(it, "", tracks, 0) }
        } else {
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            listOf("ZeroPlayer", "YumaPlayer")
                .map { File(musicDir, it) }
                .filter { it.isDirectory }
                .forEach { root -> walkFile(root, root, tracks) }
        }
        val broken = tracks.filter { it.problem != LibraryCheck.Problem.OK }
        val byPath = tracks.associateBy { it.path }
        val dups = LibraryCheck.duplicateGroups(tracks.map { it.path }).map { g -> g.mapNotNull { byPath[it] } }
        LibraryReport(tracks, dups, broken)
    }

    /** Análise espectral das faixas saudáveis (decodifica ~12 s de cada; leva alguns segundos por faixa). */
    suspend fun spectral(report: LibraryReport, onProgress: (Int, Int) -> Unit = { _, _ -> }): LibraryReport =
        withContext(Dispatchers.IO) {
            val ok = report.tracks.filter { it.problem == LibraryCheck.Problem.OK }
            val found = mutableListOf<Pair<ScannedTrack, LibraryCheck.Spectral>>()
            var done = 0
            for (t in ok) {
                val pcm = PcmSampler.decode(context, t.file, t.doc?.uri)
                if (pcm != null) {
                    val r = LibraryCheck.spectralCheck(pcm.samples, pcm.sampleRate)
                    if (r.suspicious) found += t to r
                }
                done++
                onProgress(done, ok.size)
            }
            report.copy(suspicious = found, spectralChecked = done)
        }

    /**
     * Move os itens para a pasta de revisão. Em arquivos locais fora de SAF sem posse direta
     * (Scoped Storage), faz cópia segura validando tamanho e retorna os URIs originais pendentes
     * de remoção via `MediaStore.createDeleteRequest`.
     */
    suspend fun quarantine(items: List<ScannedTrack>): QuarantineResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext QuarantineResult()
        var moved = 0
        var copiedPendingDelete = 0
        var failed = 0
        val pendingDeleteUris = ArrayList<Uri>()

        val tree = treeUriProvider()
        if (tree.isNotEmpty()) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(tree))
                ?: return@withContext QuarantineResult(failed = items.size)
            val target = root.findFile(reviewFolder) ?: root.createDirectory(reviewFolder)
                ?: return@withContext QuarantineResult(failed = items.size)
            for (t in items) {
                val doc = t.doc
                val parent = t.parent
                if (doc == null || parent == null) {
                    failed++
                    continue
                }
                val movedDoc = runCatching {
                    DocumentsContract.moveDocument(context.contentResolver, doc.uri, parent.uri, target.uri) != null
                }.getOrDefault(false)
                if (movedDoc) {
                    moved++
                } else {
                    failed++
                }
            }
        } else {
            val target = File(reviewRootDirProvider(), reviewFolder).apply { runCatching { mkdirs() } }
            for (t in items) {
                val f = t.file
                if (f == null) {
                    failed++
                    continue
                }
                val dest = uniqueDestination(target, f)
                if (localOps.rename(f, dest)) {
                    moved++
                    continue
                }
                val expectedSize = f.length().takeIf { it > 0L || t.size <= 0L } ?: t.size
                val copied = localOps.copyToReview(f, target, dest.name, expectedSize)
                if (copied == null) {
                    failed++
                    continue
                }
                when (val deleteResult = localOps.deleteOriginal(f)) {
                    OriginalDeleteResult.Deleted -> moved++
                    is OriginalDeleteResult.PendingSystemDelete -> {
                        copiedPendingDelete++
                        pendingDeleteUris += deleteResult.uri
                    }
                    OriginalDeleteResult.Failed -> {
                        copied.rollback()
                        failed++
                    }
                }
            }
        }
        QuarantineResult(
            moved = moved,
            copiedPendingDelete = copiedPendingDelete,
            failed = failed,
            pendingDeleteUris = pendingDeleteUris.distinct(),
        )
    }

    /** Pedido do sistema (Android 11+) para remover originais já copiados com segurança para revisão. */
    fun createDeleteRequest(uris: List<Uri>): IntentSender? = localOps.createDeleteRequest(uris)

    private fun uniqueDestination(targetDir: File, source: File): File {
        var dest = File(targetDir, source.name)
        var i = 2
        while (dest.exists()) {
            dest = File(targetDir, "${source.nameWithoutExtension} ($i).${source.extension}")
            i++
        }
        return dest
    }

    private fun header(open: () -> InputStream?): ByteArray =
        runCatching {
            open()?.use { input ->
                val buf = ByteArray(42)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                buf.copyOf(read)
            }
        }.getOrNull() ?: ByteArray(0)

    private fun walkFile(root: File, dir: File, out: MutableList<ScannedTrack>) {
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (f.isDirectory) {
                if (f.name != reviewFolder) walkFile(root, f, out)
            } else if (f.name.endsWith(".flac", ignoreCase = true)) {
                val h = header { f.inputStream() }
                out += ScannedTrack(
                    path = f.relativeTo(root).path,
                    size = f.length(),
                    problem = LibraryCheck.classify(f.length(), h),
                    info = LibraryCheck.parseStreamInfo(h),
                    file = f,
                )
            }
        }
    }

    private fun walkDoc(dir: DocumentFile, prefix: String, out: MutableList<ScannedTrack>, depth: Int) {
        if (depth > 6) return
        for (d in dir.listFiles()) {
            val name = d.name ?: continue
            if (d.isDirectory) {
                if (name != reviewFolder) walkDoc(d, "$prefix$name/", out, depth + 1)
            } else if (name.endsWith(".flac", ignoreCase = true)) {
                val h = header { context.contentResolver.openInputStream(d.uri) }
                out += ScannedTrack(
                    path = "$prefix$name",
                    size = d.length(),
                    problem = LibraryCheck.classify(d.length(), h),
                    info = LibraryCheck.parseStreamInfo(h),
                    doc = d,
                    parent = dir,
                )
            }
        }
    }
}
