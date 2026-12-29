package re.muwmix.yuma.download

import kotlinx.coroutines.CancellationException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.documentfile.provider.DocumentFile
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Um arquivo de áudio encontrado numa pasta de álbum (SAF, MediaStore ou arquivo comum). */
data class AudioEntry(
    val name: String,
    val length: Long,
    val uri: Uri,
    private val opener: () -> InputStream?,
) {
    fun open(): InputStream? = runCatching { opener() }.getOrNull()
}

/** Resultado de uma gravação: URI do arquivo e um caminho legível para mostrar ao usuário. */
data class SavedAudio(val uri: Uri, val displayPath: String, val bytes: Long)

/**
 * Pasta de um álbum (`<raiz>/<Artista>/<Álbum>`) onde downloads são procurados e gravados.
 * Três formas: pasta SAF escolhida pelo usuário, MediaStore (`Music/ZeroPlayer`, Android 10+) ou
 * arquivo comum (Android 9 e anteriores, e leitura da pasta legada `Music/YumaPlayer`).
 */
sealed class AlbumFolder {
    abstract val writable: Boolean

    abstract fun entries(): List<AudioEntry>

    abstract fun delete(entry: AudioEntry): Boolean

    /** Renomeia [entry] dentro desta pasta. null quando o provedor recusa. */
    abstract fun rename(entry: AudioEntry, newName: String): AudioEntry?

    /** Grava `$baseName.$ext`. Em falha apaga o que ficou pela metade e relança a exceção. */
    abstract fun write(baseName: String, ext: String, mime: String, writer: (OutputStream) -> Unit): SavedAudio

    class Saf(private val context: Context, val dir: DocumentFile) : AlbumFolder() {
        override val writable: Boolean get() = true

        override fun entries(): List<AudioEntry> =
            runCatching { dir.listFiles().toList() }.getOrDefault(emptyList())
                .filter { it.isFile }
                .mapNotNull { f ->
                    val name = f.name ?: return@mapNotNull null
                    AudioEntry(name, f.length(), f.uri) { context.contentResolver.openInputStream(f.uri) }
                }

        override fun delete(entry: AudioEntry): Boolean =
            runCatching { DocumentFile.fromSingleUri(context, entry.uri)?.delete() == true }.getOrDefault(false)

        override fun rename(entry: AudioEntry, newName: String): AudioEntry? =
            runCatching { DocumentsContract.renameDocument(context.contentResolver, entry.uri, newName) }
                .onFailure { Timber.tag(TAG).w(it, "SAF recusou renomear '%s'", entry.name) }
                .getOrNull()
                ?.let { uri -> AudioEntry(newName, entry.length, uri) { context.contentResolver.openInputStream(uri) } }

        override fun write(baseName: String, ext: String, mime: String, writer: (OutputStream) -> Unit): SavedAudio {
            val unfinished = fill(FlacReplacement.unfinishedBase(baseName), mime, writer)
            if (unfinished.renameTo("$baseName.$ext")) return saved(unfinished, baseName, ext)
            // Alguns provedores não renomeiam: neles a gravação é feita direto com o nome da música.
            Timber.tag(TAG).w("O provedor não renomeia; gravando '%s' direto", baseName)
            unfinished.delete()
            val file =
                fill(baseName, mime, writer) { created ->
                    fixSafDisplayName(created.name, baseName, ext)?.let { wanted ->
                        if (!created.renameTo(wanted)) Timber.tag(TAG).w("Não deu para renomear '%s' para '%s'", created.name, wanted)
                    }
                }
            return saved(file, baseName, ext)
        }

        /** Cria e preenche um arquivo. Só o nome-base: o provedor pode acrescentar a extensão do MIME. */
        private fun fill(
            name: String,
            mime: String,
            writer: (OutputStream) -> Unit,
            onCreated: (DocumentFile) -> Unit = {},
        ): DocumentFile {
            val file = dir.createFile(mime, name) ?: throw IOException("createFile devolveu null")
            try {
                onCreated(file)
                val out = context.contentResolver.openOutputStream(file.uri) ?: throw IOException("Sem acesso à pasta SAF")
                out.use(writer)
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            return file
        }

        private fun saved(file: DocumentFile, baseName: String, ext: String) =
            SavedAudio(file.uri, "${dir.name.orEmpty()}/${file.name ?: "$baseName.$ext"}", file.length())
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    class MediaStoreFolder(private val context: Context, val relativePath: String, override val writable: Boolean) : AlbumFolder() {
        private val collection: Uri get() = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        override fun entries(): List<AudioEntry> {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
            val out = ArrayList<AudioEntry>()
            runCatching {
                context.contentResolver.query(
                    collection,
                    projection,
                    // LIKE, e não "=": o armazenamento não diferencia maiúsculas ("Hurry up" e "Hurry Up"
                    // são a mesma pasta). Um "_" do nome casa com qualquer letra, por isso a conferência abaixo.
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(relativePath),
                    null,
                )?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val pathCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                    while (c.moveToNext()) {
                        if (!c.getString(pathCol).equals(relativePath, ignoreCase = true)) continue
                        val name = c.getString(nameCol) ?: continue
                        val uri = ContentUris.withAppendedId(collection, c.getLong(idCol))
                        out += AudioEntry(name, c.getLong(sizeCol), uri) { context.contentResolver.openInputStream(uri) }
                    }
                }
            }.onFailure { Timber.tag(TAG).w(it, "Consulta MediaStore falhou em %s", relativePath) }
            return out
        }

        override fun delete(entry: AudioEntry): Boolean =
            // Só apaga arquivos do próprio app; de outro app o Android recusa (sem diálogo aqui).
            runCatching { context.contentResolver.delete(entry.uri, null, null) > 0 }.getOrDefault(false)

        override fun rename(entry: AudioEntry, newName: String): AudioEntry? {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
            val updated =
                runCatching { context.contentResolver.update(entry.uri, values, null, null) > 0 }
                    .onFailure { Timber.tag(TAG).w(it, "MediaStore recusou renomear '%s'", entry.name) }
                    .getOrDefault(false)
            return if (updated) entry.copy(name = newName) else null
        }

        override fun write(baseName: String, ext: String, mime: String, writer: (OutputStream) -> Unit): SavedAudio {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$baseName.$ext")
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert devolveu null")
            var bytes = 0L
            try {
                val out = resolver.openOutputStream(uri, "w") ?: throw IOException("MediaStore sem stream de escrita")
                val counting = CountingOutputStream(out)
                counting.use(writer)
                bytes = counting.count
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return SavedAudio(uri, "$relativePath$baseName.$ext", bytes)
        }
    }

    class FileFolder(private val context: Context, val dir: File, override val writable: Boolean) : AlbumFolder() {
        override fun entries(): List<AudioEntry> =
            dir.listFiles().orEmpty().filter { it.isFile }.map { f ->
                AudioEntry(f.name, f.length(), Uri.fromFile(f)) { f.inputStream() }
            }

        override fun delete(entry: AudioEntry): Boolean = File(dir, entry.name).delete()

        override fun rename(entry: AudioEntry, newName: String): AudioEntry? {
            val to = File(dir, newName)
            if (to.exists() || !File(dir, entry.name).renameTo(to)) return null
            return AudioEntry(newName, to.length(), Uri.fromFile(to)) { to.inputStream() }
        }

        override fun write(baseName: String, ext: String, mime: String, writer: (OutputStream) -> Unit): SavedAudio {
            val file = File(dir, "$baseName.$ext")
            val unfinished = File(dir, "${FlacReplacement.unfinishedBase(baseName)}.$ext")
            try {
                FileOutputStream(unfinished).use(writer)
                if (!unfinished.renameTo(file)) throw IOException("Não deu para dar o nome final a '${file.name}'")
            } catch (e: Exception) {
                unfinished.delete()
                throw e
            }
            scan(file, mime)
            return SavedAudio(Uri.fromFile(file), file.absolutePath, file.length())
        }

        /** MP3/M4A na mesma partição: rename atômico sem cópia dupla. */
        fun moveInto(tmp: File, baseName: String, ext: String, mime: String): SavedAudio? {
            val file = File(dir, "$baseName.$ext")
            if (!tmp.renameTo(file)) return null
            scan(file, mime)
            return SavedAudio(Uri.fromFile(file), file.absolutePath, file.length())
        }

        private fun scan(file: File, mime: String) {
            runCatching { MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null) }
        }
    }
}

private const val TAG = "DownloadStorage"

/** O aparelho ficou sem espaço livre (ENOSPC), em qualquer ponto da cadeia de causas. */
internal fun Throwable.isStorageFull(): Boolean =
    generateSequence(this) { it.cause }.take(8).any { error ->
        val message = error.message.orEmpty()
        message.contains("ENOSPC") || message.contains("No space left", ignoreCase = true)
    }

/**
 * Nomes provisórios durante a gravação, sempre com a mesma extensão para o MIME não mudar: o FLAC
 * antigo que espera o novo ficar pronto (`.zp-old`) e o novo que ainda está sendo gravado (`.zp-new`).
 * Um arquivo só recebe o nome da música depois de completo: se o app morrer no meio da gravação, o
 * que sobra não é confundido com um download pronto.
 */
internal object FlacReplacement {
    private const val MARKER = ".zp-old"
    private const val UNFINISHED_MARKER = ".zp-new"

    fun unfinishedBase(baseName: String): String = baseName + UNFINISHED_MARKER

    fun isUnfinished(fileName: String): Boolean = fileName.substringBeforeLast('.').endsWith(UNFINISHED_MARKER)

    fun isSetAside(fileName: String): Boolean = fileName.substringBeforeLast('.').endsWith(MARKER)

    fun isTemporary(fileName: String): Boolean = isUnfinished(fileName) || isSetAside(fileName)

    /** "Song.zp-old.flac" -> "Song.flac". */
    fun finalName(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "")
        val base = fileName.substringBeforeLast('.').removeSuffix(MARKER).removeSuffix(UNFINISHED_MARKER)
        return if (ext.isEmpty()) base else "$base.$ext"
    }

    fun setAsideName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot <= 0) "$fileName$MARKER" else fileName.substring(0, dot) + MARKER + fileName.substring(dot)
    }
}

private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
    var count = 0L
        private set

    override fun write(b: Int) {
        delegate.write(b)
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        delegate.write(b, off, len)
        count += len
    }

    override fun flush() = delegate.flush()

    override fun close() = delegate.close()
}

/**
 * Onde os downloads FLAC/MP3 moram.
 *
 * - Pasta SAF configurada: tudo lá (`<pasta>/<Artista>/<Álbum>`). Se ela recusar a escrita, vale a pasta padrão.
 * - Sem SAF, Android 10+: `Music/ZeroPlayer/<Artista>/<Álbum>` via MediaStore (sem permissão extra).
 * - Sem SAF, Android 9-: arquivo comum em `Music/ZeroPlayer` (WRITE_EXTERNAL_STORAGE até API 28).
 * - Leitura legada: `Music/YumaPlayer` continua sendo consultada para não perder downloads antigos.
 */
object DownloadStorage {
    const val ROOT_DIR = "ZeroPlayer"
    const val LEGACY_ROOT_DIR = "YumaPlayer"

    fun relativePath(root: String, artist: String, album: String): String =
        "${Environment.DIRECTORY_MUSIC}/$root/${sanitizeFileName(artist)}/${sanitizeFileName(album)}/"

    private fun publicMusicDir(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)

    private suspend fun treeUri(context: Context): Uri? =
        context.dataStore.getAsync(DownloadLocationUriKey, "").takeIf { it.isNotEmpty() }?.let(Uri::parse)

    /** true quando o usuário escolheu uma pasta SAF. */
    suspend fun usesSaf(context: Context): Boolean = treeUri(context) != null

    sealed interface Target {
        data class Ready(val folder: AlbumFolder) : Target
        data class Unavailable(val detail: String) : Target
    }

    /** Pasta onde um novo download será gravado. Validada antes de qualquer rede/notificação. */
    suspend fun writeTarget(context: Context, saf: SafDirectoryManager, artist: String, album: String): Target {
        val app = context.applicationContext
        val tree = treeUri(app)
        if (tree != null) {
            safAlbumDirectory(saf, tree, artist, album)?.let { return Target.Ready(AlbumFolder.Saf(app, it)) }
            Timber.tag(TAG).w("Pasta escolhida indisponível; este download vai para Music/%s", ROOT_DIR)
        }
        return defaultTarget(app, artist, album)
    }

    /** Pasta do álbum dentro da pasta escolhida, ou null se ela não aceita escrita por qualquer motivo. */
    private suspend fun safAlbumDirectory(saf: SafDirectoryManager, tree: Uri, artist: String, album: String): DocumentFile? =
        try {
            saf.getOrCreateAlbumDirectory(tree, artist, album)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Não deu para criar a pasta do álbum na pasta escolhida")
            null
        }

    /** Pasta padrão `Music/ZeroPlayer`: MediaStore no Android 10+, arquivo comum antes disso. */
    internal fun defaultTarget(app: Context, artist: String, album: String): Target {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return Target.Ready(AlbumFolder.MediaStoreFolder(app, relativePath(ROOT_DIR, artist, album), writable = true))
        }
        val dir = File(File(File(publicMusicDir(), ROOT_DIR), sanitizeFileName(artist)), sanitizeFileName(album))
        if (!dir.isDirectory && !dir.mkdirs()) {
            return Target.Unavailable("mkdirs failed: ${dir.absolutePath}")
        }
        if (!dir.canWrite()) return Target.Unavailable("no write access: ${dir.absolutePath}")
        return Target.Ready(AlbumFolder.FileFolder(app, dir, writable = true))
    }

    /**
     * Grava em [target]. Se a pasta escolhida recusar a escrita no meio do caminho (permissão revogada,
     * cartão removido), grava na pasta padrão na mesma tentativa, sem baixar a faixa de novo.
     */
    internal fun writeWithFallback(
        context: Context,
        target: AlbumFolder,
        artist: String,
        album: String,
        baseName: String,
        ext: String,
        mime: String,
        writer: (OutputStream) -> Unit,
    ): SavedAudio =
        try {
            target.write(baseName, ext, mime, writer)
        } catch (e: Exception) {
            if (target !is AlbumFolder.Saf) throw e
            val fallback = (defaultTarget(context.applicationContext, artist, album) as? Target.Ready)?.folder ?: throw e
            Timber.tag(TAG).w(e, "A pasta escolhida recusou '%s'; gravando em Music/%s", baseName, ROOT_DIR)
            fallback.write(baseName, ext, mime, writer)
        }

    /**
     * Pastas onde a faixa pode já existir (sem criar nada): a pasta SAF, quando configurada, depois
     * `Music/ZeroPlayer` (que também recebe o que a pasta SAF recusou) e a pasta legada
     * `Music/YumaPlayer` (somente leitura).
     */
    suspend fun readFolders(context: Context, saf: SafDirectoryManager, artist: String, album: String): List<AlbumFolder> {
        val app = context.applicationContext
        val tree = treeUri(app)
        val chosen =
            tree?.let { uri ->
                try {
                    saf.findAlbumDirectory(uri, artist, album)?.let { AlbumFolder.Saf(app, it) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "Pasta escolhida inacessível para leitura")
                    null
                }
            }
        return listOfNotNull(chosen) + defaultRoots().mapNotNull { (root, writable) ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                AlbumFolder.MediaStoreFolder(app, relativePath(root, artist, album), writable)
            } else {
                File(File(File(publicMusicDir(), root), sanitizeFileName(artist)), sanitizeFileName(album))
                    .takeIf { it.isDirectory }
                    ?.let { AlbumFolder.FileFolder(app, it, writable) }
            }
        }
    }

    /** Raízes padrão: a atual (gravável) e a legada (só leitura). */
    private fun defaultRoots(): List<Pair<String, Boolean>> = listOf(ROOT_DIR to true, LEGACY_ROOT_DIR to false)

    /**
     * Todos os arquivos de áudio nas raízes padrão (ZeroPlayer + YumaPlayer), para auditoria de
     * consistência offline e para a tela Downloads. Ignora a pasta de revisão.
     */
    fun defaultRootEntries(context: Context, reviewFolder: String = "_Revisar (Zero Player)"): List<AudioEntry> {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val out = ArrayList<AudioEntry>()
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
            for ((root, _) in defaultRoots()) {
                runCatching {
                    app.contentResolver.query(
                        collection,
                        projection,
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf("${Environment.DIRECTORY_MUSIC}/$root/%"),
                        null,
                    )?.use { c ->
                        val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                        val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                        val pathCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                        while (c.moveToNext()) {
                            if (c.getString(pathCol)?.contains("/$reviewFolder/") == true) continue
                            val name = c.getString(nameCol) ?: continue
                            val uri = ContentUris.withAppendedId(collection, c.getLong(idCol))
                            out += AudioEntry(name, c.getLong(sizeCol), uri) { app.contentResolver.openInputStream(uri) }
                        }
                    }
                }
            }
            return out
        }
        val out = ArrayList<AudioEntry>()
        fun walk(dir: File) {
            for (child in dir.listFiles().orEmpty()) {
                if (child.isDirectory) {
                    if (child.name != reviewFolder) walk(child)
                } else {
                    out += AudioEntry(child.name, child.length(), Uri.fromFile(child)) { child.inputStream() }
                }
            }
        }
        defaultRoots().map { File(publicMusicDir(), it.first) }.filter { it.isDirectory }.forEach(::walk)
        return out
    }

    /**
     * Pasta usada por versões anteriores (escolhida via SAF em Download/): só leitura. A auditoria
     * offline, o catálogo de downloads e a tela Downloads leem as mesmas pastas.
     */
    const val LEGACY_DOWNLOAD_DIR = "Zeroplayer"
    val LEGACY_DOWNLOAD_ROOTS = listOf("${Environment.DIRECTORY_DOWNLOADS}/$LEGACY_DOWNLOAD_DIR/")

    /** [defaultRootEntries] mais a pasta legada em Download/ ([LEGACY_DOWNLOAD_ROOTS]). */
    fun allDownloadRootEntries(context: Context, reviewFolder: String = "_Revisar (Zero Player)"): List<AudioEntry> =
        defaultRootEntries(context, reviewFolder) + legacyDownloadEntries(context, reviewFolder)

    private fun legacyDownloadEntries(context: Context, reviewFolder: String): List<AudioEntry> {
        val app = context.applicationContext
        val out = ArrayList<AudioEntry>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            for (root in LEGACY_DOWNLOAD_ROOTS) {
                runCatching {
                    app.contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.RELATIVE_PATH),
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf("$root%"),
                        null,
                    )?.use { c ->
                        while (c.moveToNext()) {
                            if (c.getString(3)?.contains("/$reviewFolder/") == true) continue
                            val name = c.getString(1) ?: continue
                            val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                            out += AudioEntry(name, c.getLong(2), uri) { app.contentResolver.openInputStream(uri) }
                        }
                    }
                }
            }
            return out
        }
        fun walk(dir: File) {
            for (child in dir.listFiles().orEmpty()) {
                if (child.isDirectory) {
                    if (child.name != reviewFolder) walk(child)
                } else {
                    out += AudioEntry(child.name, child.length(), Uri.fromFile(child)) { child.inputStream() }
                }
            }
        }
        @Suppress("DEPRECATION")
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), LEGACY_DOWNLOAD_DIR)
            .takeIf { it.isDirectory }
            ?.let(::walk)
        return out
    }

    /** Primeiros bytes (cabeçalho FLAC/STREAMINFO) de um arquivo. */
    fun readHeader(entry: AudioEntry, size: Int = 42): ByteArray =
        try {
            entry.open()?.use { input ->
                val buf = ByteArray(size)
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

    /**
     * Desfaz o que uma gravação interrompida (app encerrado no meio) deixou desta faixa em [folder]: o
     * arquivo antigo volta a ter o nome dele se o novo não ficou pronto, e as sobras são apagadas.
     * Devolve a lista de arquivos já atualizada.
     */
    fun recoverInterrupted(folder: AlbumFolder, entries: List<AudioEntry>, title: String): List<AudioEntry> {
        if (!folder.writable) return entries
        fun belongsToTrack(entry: AudioEntry): Boolean {
            val name = FlacReplacement.finalName(entry.name)
            return LibraryCheck.isFlacOf(title, name) || LibraryCheck.isLossyAudioOf(title, name)
        }
        val unfinished = entries.filter { FlacReplacement.isUnfinished(it.name) && belongsToTrack(it) }
        val setAside = entries.filter { FlacReplacement.isSetAside(it.name) && belongsToTrack(it) }
        if (unfinished.isEmpty() && setAside.isEmpty()) return entries
        unfinished.forEach(folder::delete)
        for (old in setAside) {
            val name = FlacReplacement.finalName(old.name)
            val current = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (current == null) {
                Timber.tag(TAG).i("Restaurando '%s' de uma troca interrompida", name)
                folder.rename(old, name)
            } else if (!name.endsWith(".flac", ignoreCase = true) || LibraryCheck.isHealthy(current.length, readHeader(current))) {
                folder.delete(old)
            } else if (folder.delete(current)) {
                folder.rename(old, name)
            }
        }
        return folder.entries()
    }

    /** O melhor FLAC íntegro com a faixa pedida (mesmo com outro nome/acento/feat.), ou null. */
    fun findHealthyFlac(entries: List<AudioEntry>, title: String): Pair<AudioEntry, ByteArray>? =
        entries
            .filter { LibraryCheck.isFlacOf(title, it.name) }
            .map { it to readHeader(it) }
            .filter { (entry, header) -> LibraryCheck.isHealthy(entry.length, header) }
            .maxWithOrNull(
                compareBy(
                    { (_, header) -> LibraryCheck.parseStreamInfo(header)?.bitsPerSample ?: 0 },
                    { (_, header) -> LibraryCheck.parseStreamInfo(header)?.sampleRate ?: 0 },
                ),
            )

    /** Nome do arquivo [uri] e todos os arquivos da pasta dele, ou null (pasta SAF, ou arquivo que sumiu). */
    fun folderOf(context: Context, uri: Uri): Pair<String, List<AudioEntry>>? {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: return null)
            return file.name to AlbumFolder.FileFolder(context, file.parentFile ?: return null, writable = false).entries()
        }
        if (uri.authority != MediaStore.AUTHORITY || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH)
        val (name, path) =
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) to c.getString(1) else null
            } ?: return null
        if (name == null || path == null) return null
        return name to AlbumFolder.MediaStoreFolder(context, path, writable = false).entries()
    }

    /** MP3 completo da faixa pedida, ou null. */
    fun findHealthyMp3(entries: List<AudioEntry>, title: String): AudioEntry? =
        entries.firstOrNull { LibraryCheck.isMp3Of(title, it.name) && it.length >= LibraryCheck.MIN_AUDIO_BYTES }

    /** Melhor cópia lossy íntegra de alta qualidade (MP3 > M4A) da faixa pedida, ou null. */
    fun findHealthyLossy(entries: List<AudioEntry>, title: String): AudioEntry? =
        entries
            .filter { LibraryCheck.isLossyAudioOf(title, it.name) && it.length >= LibraryCheck.MIN_AUDIO_BYTES }
            .maxByOrNull { LibraryCheck.qualityRank(it.name.substringAfterLast('.', ""), null) }
}
