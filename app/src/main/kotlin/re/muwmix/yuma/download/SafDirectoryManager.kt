package re.muwmix.yuma.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private val FORBIDDEN_FILE_NAME_CHARS = Regex("[\\\\/:*?\"<>|]")
private val CONTROL_FILE_NAME_CHARS = Regex("[\\u0000-\\u001F\\u007F]")
private val WHITESPACE_RUNS = Regex("\\s+")
private const val MAX_FILE_NAME_LENGTH = 200
private const val FALLBACK_FILE_NAME = "untitled"

fun sanitizeFileName(name: String): String {
    val sanitized =
        name
            .replace(CONTROL_FILE_NAME_CHARS, "")
            .replace(FORBIDDEN_FILE_NAME_CHARS, "_")
            .trim()
            .replace(WHITESPACE_RUNS, " ")
            .trim('.')
            .trim()
    if (sanitized.isEmpty() || sanitized == "." || sanitized == "..") return FALLBACK_FILE_NAME
    return if (sanitized.length > MAX_FILE_NAME_LENGTH) {
        sanitized.take(MAX_FILE_NAME_LENGTH).trimEnd('.', ' ').ifEmpty { FALLBACK_FILE_NAME }
    } else {
        sanitized
    }
}

/**
 * Nome final de um arquivo criado via SAF. Alguns DocumentsProviders acrescentam a extensão do MIME
 * ao nome pedido (`faixa.flac` vira `faixa.flac.flac`) e outros não acrescentam nada (`faixa` sem
 * extensão). Devolve o nome correto (`$baseName.$ext`) quando [resultName] precisa ser renomeado, ou
 * null quando já está certo (inclusive sufixos de deduplicação como `faixa (1).flac`).
 */
internal fun fixSafDisplayName(resultName: String?, baseName: String, ext: String): String? {
    val wanted = "$baseName.$ext"
    val name = resultName ?: return wanted
    if (name == wanted) return null
    if (name.endsWith(".$ext.$ext", ignoreCase = true)) return wanted
    if (!name.endsWith(".$ext", ignoreCase = true)) return wanted
    return null
}

/**
 * Pastas de download no SAF (pasta escolhida pelo usuário). Uma instância por app ([Singleton]):
 * vários downloads paralelos compartilham o cache e os locks, então a mesma pasta de artista/álbum
 * nunca é criada em duplicidade por workers concorrentes.
 */
@Singleton
class SafDirectoryManager internal constructor(
    private val context: Context,
    private val rootResolver: (Uri) -> DocumentFile?,
    private val storeTreeUri: suspend (String?) -> Unit,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        rootResolver = { uri -> DocumentFile.fromTreeUri(context, uri) },
        storeTreeUri = { value ->
            context.dataStore.edit { prefs ->
                if (value == null) prefs.remove(DownloadLocationUriKey) else prefs[DownloadLocationUriKey] = value
            }
        },
    )

    // Pastas já resolvidas nesta execução: guarda o próprio DocumentFile (nunca refaz fromTreeUri
    // com a URI de uma subpasta, que devolveria a raiz da árvore).
    private val folderCache = ConcurrentHashMap<String, DocumentFile>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(key: String): Mutex = locks.getOrPut(key) { Mutex() }

    /**
     * Grava a pasta escolhida pelo usuário só depois de a permissão persistente ser concedida e a
     * pasta aceitar escrita. Devolve false (sem salvar nada) se o Android recusar.
     */
    suspend fun persistTreeUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val taken = runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            .onFailure { Timber.tag(TAG).w(it, "takePersistableUriPermission falhou") }
            .isSuccess
        val writable = taken && runCatching { rootResolver(uri)?.canWrite() == true }.getOrDefault(false)
        if (!writable) {
            if (taken) runCatching { context.contentResolver.releasePersistableUriPermission(uri, flags) }
            return@withContext false
        }
        clearCache()
        storeTreeUri(uri.toString())
        true
    }

    /** Volta para a pasta padrão (Music/ZeroPlayer via MediaStore). */
    suspend fun clearTreeUri() {
        clearCache()
        storeTreeUri(null)
    }

    /**
     * Gets or creates a directory hierarchy: [PickedFolder]/[Artist]/[Album]
     * Returns the DocumentFile for the Album directory, or null if it fails.
     */
    suspend fun getOrCreateAlbumDirectory(
        baseTreeUri: Uri,
        artist: String,
        album: String
    ): DocumentFile? = withContext(Dispatchers.IO) {
        val artistName = sanitizeFileName(artist)
        val albumName = sanitizeFileName(album)
        val albumKey = "$baseTreeUri/$artistName/$albumName"
        cachedDir(albumKey)?.let { return@withContext it }

        val rootDir = getRootDirectory(baseTreeUri) ?: return@withContext null
        val artistDir = getOrCreateChild(rootDir, artistName, "$baseTreeUri/$artistName") ?: return@withContext null
        getOrCreateChild(artistDir, albumName, albumKey)
    }

    /**
     * Read-only lookup for [PickedFolder]/[Artist]/[Album] without creating empty folders.
     */
    suspend fun findAlbumDirectory(
        baseTreeUri: Uri,
        artist: String,
        album: String,
    ): DocumentFile? = withContext(Dispatchers.IO) {
        val artistName = sanitizeFileName(artist)
        val albumName = sanitizeFileName(album)
        val albumKey = "$baseTreeUri/$artistName/$albumName"
        cachedDir(albumKey)?.let { return@withContext it }
        // Sem permissão persistida a consulta DocumentFile.exists() dispara NPE (Cursor nulo) a cada faixa.
        if (!hasPersistedPermission(baseTreeUri)) return@withContext null
        val rootDir = runCatching { rootResolver(baseTreeUri)?.takeIf { it.exists() } }.getOrNull()
            ?: return@withContext null
        val artistDir = rootDir.findFile(artistName)?.takeIf { it.isDirectory } ?: return@withContext null
        artistDir.findFile(albumName)?.takeIf { it.isDirectory }?.also { folderCache[albumKey] = it }
    }

    /**
     * Raiz da árvore com escrita garantida, ou null: aí este download usa a pasta padrão. A escolha do
     * usuário só é esquecida se a permissão da pasta não existe mais. Com o cartão SD fora ela continua
     * salva, e os downloads voltam para lá quando ele voltar.
     */
    private suspend fun getRootDirectory(treeUri: Uri): DocumentFile? {
        val root = try {
            rootResolver(treeUri)?.takeIf { it.canWrite() }
        } catch (e: SecurityException) {
            Timber.tag(TAG).w(e, "Sem acesso à pasta SAF")
            null
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Pasta SAF inacessível")
            null
        }
        if (root == null) {
            if (hasPersistedPermission(treeUri)) {
                Timber.tag(TAG).w("Pasta SAF indisponível agora; este download usa a pasta padrão")
            } else {
                Timber.tag(TAG).w("Permissão da pasta SAF revogada; voltando para a pasta padrão")
                clearTreeUri()
            }
        }
        return root
    }

    private fun hasPersistedPermission(treeUri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == treeUri }

    private fun cachedDir(key: String): DocumentFile? {
        val cached = folderCache[key] ?: return null
        return if (runCatching { cached.exists() }.getOrDefault(false)) cached else {
            folderCache.remove(key)
            null
        }
    }

    /** Busca ou cria [dirName] em [parentDir] sob um lock por pasta (sem pastas duplicadas). */
    private suspend fun getOrCreateChild(parentDir: DocumentFile, dirName: String, key: String): DocumentFile? {
        cachedDir(key)?.let { return it }
        return lockFor(key).withLock {
            cachedDir(key)?.let { return@withLock it }
            val dir = parentDir.findFile(dirName)?.takeIf { it.isDirectory } ?: parentDir.createDirectory(dirName)
            dir?.also { folderCache[key] = it }
        }
    }

    /** Esquece as pastas resolvidas (ex.: o usuário trocou a pasta de destino). */
    fun clearCache() {
        folderCache.clear()
    }

    private companion object {
        const val TAG = "SafDirectoryManager"
    }
}
