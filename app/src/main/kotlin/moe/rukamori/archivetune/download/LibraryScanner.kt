package moe.rukamori.archivetune.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import java.io.File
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
class LibraryScanner(private val context: Context) {
    private val reviewFolder = "_Revisar (Zero Player)"

    suspend fun scan(): LibraryReport = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<ScannedTrack>()
        val tree = context.dataStore.getAsync(DownloadLocationUriKey, "")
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

    /** Move os itens para a pasta de revisão. Devolve quantos foram movidos. */
    suspend fun quarantine(items: List<ScannedTrack>): Int = withContext(Dispatchers.IO) {
        var moved = 0
        val tree = context.dataStore.getAsync(DownloadLocationUriKey, "")
        if (tree.isNotEmpty()) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(tree)) ?: return@withContext 0
            val target = root.findFile(reviewFolder) ?: root.createDirectory(reviewFolder) ?: return@withContext 0
            for (t in items) {
                val doc = t.doc ?: continue
                val parent = t.parent ?: continue
                val ok = runCatching {
                    DocumentsContract.moveDocument(context.contentResolver, doc.uri, parent.uri, target.uri) != null
                }.getOrDefault(false)
                if (ok) moved++
            }
        } else {
            val root = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "YumaPlayer")
            val target = File(root, reviewFolder).apply { mkdirs() }
            for (t in items) {
                val f = t.file ?: continue
                var dest = File(target, f.name)
                var i = 2
                while (dest.exists()) dest = File(target, "${f.nameWithoutExtension} ($i).${f.extension}").also { i++ }
                if (f.renameTo(dest)) moved++
            }
        }
        moved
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
