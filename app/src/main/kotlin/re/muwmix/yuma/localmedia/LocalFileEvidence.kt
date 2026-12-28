/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.localmedia

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.io.File
import java.util.Locale

/** O que dá para afirmar sobre um arquivo local. Só [GONE] autoriza apagar o registro dele. */
internal enum class FileState { PRESENT, GONE, UNKNOWN }

/** Resposta do provedor da pasta escolhida: achou o documento, não achou, ou não deu para perguntar. */
internal enum class DocumentAnswer { FOUND, NOT_FOUND, NO_ANSWER }

/**
 * Uma leitura completa do MediaStore: o volume de cada áudio que apareceu ([volumeById]) e os volumes que
 * ficaram montados do começo ao fim dela ([readVolumes]). O MediaStore só mostra volumes montados: um ID que
 * não apareceu pode ser de um arquivo apagado ou de um cartão SD que está fora.
 */
internal data class MediaStoreReading(
    val volumeById: Map<Long, String>,
    val readVolumes: Set<String>,
)

/** Regras puras (sem Android). Sem prova de que o arquivo sumiu, a resposta é [FileState.UNKNOWN]. */
internal object LocalFileRules {
    private const val ANY_EXTERNAL_VOLUME = "external"
    private val MEDIA_STORE_AUDIO = Regex("""^content://media/([^/]+)/audio/media/(\d+)$""")
    private val STORAGE_PATH = Regex("""^/storage/([^/]+)/""")

    /**
     * [reading] é null quando o MediaStore não pôde ser lido (sem permissão, consulta nula ou erro).
     * [knownVolume] é o volume em que o app já viu cada ID: o URI `external` não diz qual é.
     */
    fun mediaStoreState(
        uri: String,
        reading: MediaStoreReading?,
        knownVolume: (Long) -> String?,
    ): FileState {
        if (reading == null) return FileState.UNKNOWN
        val match = MEDIA_STORE_AUDIO.matchEntire(uri) ?: return FileState.UNKNOWN
        val id = match.groupValues[2].toLongOrNull() ?: return FileState.UNKNOWN
        if (id in reading.volumeById) return FileState.PRESENT
        val volume = match.groupValues[1].lowercase(Locale.ROOT).takeUnless { it == ANY_EXTERNAL_VOLUME } ?: knownVolume(id)
        return if (volume != null && volume in reading.readVolumes) FileState.GONE else FileState.UNKNOWN
    }

    /**
     * Das músicas que a varredura não trouxe ([missingFromScan]), as que podem sair do banco: o arquivo sumiu,
     * ou ele está no aparelho e foi o filtro de pasta ou de duração do usuário que o deixou de fora.
     */
    fun removableAfterScan(
        missingFromScan: List<String>,
        reading: MediaStoreReading?,
        stateOf: (String) -> FileState,
    ): List<String> =
        missingFromScan.filter { uri ->
            when (stateOf(uri)) {
                FileState.GONE -> true
                FileState.PRESENT -> isOnReadVolume(uri, reading)
                FileState.UNKNOWN -> false
            }
        }

    /**
     * Arquivo de uma pasta escolhida pelo usuário: só sumiu se ele não foi achado e a raiz da pasta
     * ([treeRoot]) responde. Com o cartão fora, nenhum dos dois é achado.
     */
    fun documentState(
        document: DocumentAnswer,
        treeRoot: () -> DocumentAnswer,
    ): FileState =
        when (document) {
            DocumentAnswer.FOUND -> FileState.PRESENT
            DocumentAnswer.NOT_FOUND -> if (treeRoot() == DocumentAnswer.FOUND) FileState.GONE else FileState.UNKNOWN
            DocumentAnswer.NO_ANSWER -> FileState.UNKNOWN
        }

    /** O arquivo aparece no MediaStore e o volume dele esteve montado durante toda a leitura. */
    private fun isOnReadVolume(
        uri: String,
        reading: MediaStoreReading?,
    ): Boolean {
        val id = MEDIA_STORE_AUDIO.matchEntire(uri)?.groupValues?.get(2)?.toLongOrNull() ?: return false
        val volume = reading?.volumeById?.get(id) ?: return false
        return volume in reading.readVolumes
    }

    /** Volume de um caminho do Android 9 ou anterior, com os mesmos nomes que o MediaStore usa depois dele. */
    fun volumeOfPath(
        path: String,
        primaryRoot: String,
    ): String? =
        if (path.startsWith("$primaryRoot/")) {
            LocalFileEvidence.EXTERNAL_PRIMARY_VOLUME_NAME
        } else {
            STORAGE_PATH.find(path)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
        }

    /** Desfaz [volumeRecords]: o último volume em que cada ID foi visto. */
    fun knownVolumes(records: Map<String, String>): Map<Long, String> =
        buildMap {
            for ((volume, ids) in records) {
                ids.split(',').forEach { id -> id.toLongOrNull()?.let { put(it, volume) } }
            }
        }

    /**
     * O que guardar para a próxima vez, um registro por volume com os IDs dele. Volume fora desta leitura fica
     * como estava. Com [dropMissing], os IDs que sumiram de um volume lido saem do registro.
     */
    fun volumeRecords(
        reading: MediaStoreReading,
        stored: Map<String, String>,
        dropMissing: Boolean,
    ): Map<String, String> {
        val seen = reading.volumeById.entries.groupBy({ it.value }, { it.key })
        return stored +
            reading.readVolumes.associateWith { volume ->
                val before = if (dropMissing) emptyList() else stored[volume].orEmpty().split(',').mapNotNull(String::toLongOrNull)
                (seen[volume].orEmpty() + before).distinct().sorted().joinToString(",")
            }
    }
}

/** O MediaStore só mostra os arquivos dos outros apps com esta permissão. Sem ela não há erro: eles somem da consulta. */
internal fun hasAudioReadPermission(context: Context): Boolean {
    val permission =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

/** Diz se um arquivo registrado pelo app sumiu mesmo do aparelho, a partir de uma leitura do MediaStore ([reading]). */
internal class LocalFileEvidence private constructor(
    private val context: Context,
    val reading: MediaStoreReading?,
) {
    private val preferences: SharedPreferences = context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
    private val knownVolumes: Map<Long, String> by lazy { LocalFileRules.knownVolumes(storedRecords()) }

    fun stateOf(uri: String): FileState =
        when {
            uri.startsWith("content://${MediaStore.AUTHORITY}/") -> LocalFileRules.mediaStoreState(uri, reading) { knownVolumes[it] }
            uri.startsWith("file://") -> plainFileState(uri)
            else -> documentState(Uri.parse(uri))
        }

    /**
     * Guarda o volume de cada áudio visto. [dropMissing] só depois que os registros dos arquivos que sumiram já
     * saíram do banco e do índice: sem o volume guardado, a próxima leitura não teria mais como prová-lo.
     */
    fun rememberVolumes(dropMissing: Boolean) {
        val stored = storedRecords()
        val updated = LocalFileRules.volumeRecords(reading ?: return, stored, dropMissing)
        if (updated == stored) return
        val editor = preferences.edit()
        updated.forEach { (volume, ids) -> editor.putString(volume, ids) }
        editor.apply()
    }

    private fun storedRecords(): Map<String, String> =
        preferences.all.mapNotNull { (volume, ids) -> (ids as? String)?.let { volume to it } }.toMap()

    private fun plainFileState(uri: String): FileState {
        val file = File(Uri.parse(uri).path ?: return FileState.UNKNOWN)
        return when {
            file.exists() -> FileState.PRESENT
            reading == null -> FileState.UNKNOWN
            // No Android 10 o app não enxerga pelo caminho os arquivos de outros apps, mesmo com a permissão.
            Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> FileState.UNKNOWN
            Environment.getExternalStorageState(file) == Environment.MEDIA_MOUNTED -> FileState.GONE
            else -> FileState.UNKNOWN
        }
    }

    private fun documentState(uri: Uri): FileState =
        LocalFileRules.documentState(ask(uri)) {
            if (DocumentsContract.isTreeUri(uri)) {
                ask(DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)))
            } else {
                DocumentAnswer.NO_ANSWER
            }
        }

    private fun ask(document: Uri): DocumentAnswer =
        try {
            val found =
                context.contentResolver
                    .query(document, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                    ?.use { it.moveToFirst() } == true
            if (found) DocumentAnswer.FOUND else DocumentAnswer.NOT_FOUND
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: IllegalArgumentException) {
            // Antes de consultar um arquivo da pasta, o Android confere se ele é filho dela. Para um arquivo que
            // não existe (apagado, ou cartão fora), essa conferência lança esta exceção em vez de devolver null.
            DocumentAnswer.NOT_FOUND
        } catch (e: RuntimeException) {
            Timber.tag(LogTag).w(e, "Não deu para conferir o arquivo %s", document)
            DocumentAnswer.NO_ANSWER
        }

    companion object {
        internal const val EXTERNAL_PRIMARY_VOLUME_NAME = "external_primary"
        private const val PreferencesName = "local_media_volumes"
        private const val LogTag = "LocalFileEvidence"

        /** Volumes externos montados que o app pode ler agora. Sem a permissão de áudio, nenhum. */
        fun readableVolumes(context: Context): Set<String> =
            when {
                !hasAudioReadPermission(context) -> emptySet()
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    MediaStore.getExternalVolumeNames(context).mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
                else ->
                    context
                        .getSystemService(StorageManager::class.java)
                        ?.storageVolumes
                        .orEmpty()
                        .filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
                        .mapNotNullTo(HashSet()) { if (it.isPrimary) EXTERNAL_PRIMARY_VOLUME_NAME else it.uuid?.lowercase(Locale.ROOT) }
            }

        /**
         * Lê o MediaStore agora. Numa varredura que acabou de terminar, [mountedBefore] são os volumes que estavam
         * montados quando ela começou: um cartão que entrou ou saiu no meio não conta como lido.
         */
        fun collect(
            context: Context,
            mountedBefore: Set<String>? = null,
        ): LocalFileEvidence {
            val app = context.applicationContext
            return LocalFileEvidence(app, read(app, mountedBefore ?: readableVolumes(app)))
        }

        private fun read(
            context: Context,
            mountedBefore: Set<String>,
        ): MediaStoreReading? {
            if (mountedBefore.isEmpty()) return null
            val volumeById =
                try {
                    queryVolumeById(context)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: RuntimeException) {
                    Timber.tag(LogTag).w(e, "Não deu para ler o MediaStore")
                    null
                } ?: return null
            return MediaStoreReading(volumeById, mountedBefore intersect readableVolumes(context))
        }

        /** Uma única consulta leve ao MediaStore (O(1) por música depois, mesmo com milhares). null se ele não respondeu. */
        private fun queryVolumeById(context: Context): Map<Long, String>? {
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

            @Suppress("DEPRECATION")
            val volumeColumn = if (modern) MediaStore.MediaColumns.VOLUME_NAME else MediaStore.MediaColumns.DATA

            @Suppress("DEPRECATION")
            val primaryRoot = Environment.getExternalStorageDirectory().path
            return context.contentResolver
                .query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns._ID, volumeColumn),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val volumeById = HashMap<Long, String>(512)
                    while (cursor.moveToNext()) {
                        val value = cursor.getString(1).orEmpty()
                        volumeById[cursor.getLong(0)] =
                            if (modern) value.lowercase(Locale.ROOT) else LocalFileRules.volumeOfPath(value, primaryRoot).orEmpty()
                    }
                    volumeById
                }
        }
    }
}
