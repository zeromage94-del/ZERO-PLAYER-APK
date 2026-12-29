/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CommunityCustomServerApiKeyKey
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.GeminiApiKeyEncryptedKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.constants.OpenRouterApiKeyEncryptedKey
import re.muwmix.yuma.constants.QobuzAppIdKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey
import re.muwmix.yuma.constants.SavedAccountsKey
import re.muwmix.yuma.db.InternalDatabase
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.RestoredDatabaseState
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.db.inspectRestoredDatabase
import re.muwmix.yuma.extensions.zipInputStream
import re.muwmix.yuma.download.LocalIntegrityReport
import re.muwmix.yuma.download.LocalLibraryIntegrityChecker
import re.muwmix.yuma.extensions.zipOutputStream
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.queue.PersistedQueueFile
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.reportException
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.PushbackReader
import java.io.Reader
import java.util.zip.ZipEntry
import javax.inject.Inject
import kotlin.math.roundToInt

data class BackupRestoreProgressUi(
    val title: String,
    val step: String,
    val percent: Int,
    val indeterminate: Boolean,
)

enum class BackupCategory {
    LIBRARY,
    ACCOUNT,
    SETTINGS,
}

data class BackupValidationResult(
    val isValid: Boolean,
    val availableCategories: Set<BackupCategory>,
    val errorMessage: String?,
)

internal fun readCsvRecords(reader: Reader): Sequence<List<String>> =
    sequence {
        val pushbackReader = if (reader is PushbackReader) reader else PushbackReader(reader, 1)
        val record = ArrayList<String>(8)
        val field = StringBuilder(64)
        var inQuotes = false

        fun endField() {
            record.add(field.toString())
            field.setLength(0)
        }

        suspend fun SequenceScope<List<String>>.endRecord() {
            endField()
            val anyContent = record.any { it.isNotBlank() }
            if (anyContent) {
                yield(record.toList())
            }
            record.clear()
        }

        while (true) {
            val value = pushbackReader.read()
            if (value == -1) {
                if (field.isNotEmpty() || record.isNotEmpty()) {
                    endRecord()
                }
                break
            }

            val ch = value.toChar()
            when (ch) {
                '"' -> {
                    if (inQuotes) {
                        val next = pushbackReader.read()
                        if (next == '"'.code) {
                            field.append('"')
                        } else {
                            inQuotes = false
                            if (next != -1) pushbackReader.unread(next)
                        }
                    } else {
                        if (field.isEmpty()) {
                            inQuotes = true
                        } else {
                            field.append('"')
                        }
                    }
                }

                ',' -> {
                    if (inQuotes) {
                        field.append(',')
                    } else {
                        endField()
                    }
                }

                '\n' -> {
                    if (inQuotes) {
                        field.append('\n')
                    } else {
                        endRecord()
                    }
                }

                '\r' -> {
                    if (inQuotes) {
                        field.append('\r')
                    } else {
                        val next = pushbackReader.read()
                        if (next != '\n'.code && next != -1) pushbackReader.unread(next)
                        endRecord()
                    }
                }

                else -> {
                    field.append(ch)
                }
            }
        }
    }

/**
 * Troca o banco por [stagedDir], já com os arquivos prontos. Apaga antes todos os auxiliares: um `-wal` do banco
 * antigo seria aplicado pelo SQLite sobre o banco restaurado. Chamar só com o banco fechado.
 */
internal fun replaceDatabaseFiles(
    dbFile: File,
    stagedDir: File,
) {
    val staged = stagedDir.resolve(dbFile.name)
    check(staged.isFile) { "Staged database is missing" }
    listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
        val current = dbFile.resolveSibling(dbFile.name + suffix)
        check(current.delete() || !current.exists()) { "Could not replace ${current.name}" }
    }
    stagedDir.listFiles().orEmpty().filter { it.name.startsWith(dbFile.name) }.sortedByDescending { it.name }.forEach { file ->
        check(file.renameTo(dbFile.resolveSibling(file.name))) { "Could not restore ${file.name}" }
    }
}

internal fun parseM3uLines(lines: List<String>): ArrayList<Song> {
    val out = ArrayList<Song>()
    val firstLine = lines.firstOrNull()?.removePrefix("\uFEFF") ?: return out
    if (!firstLine.startsWith("#EXTM3U")) return out
    lines.forEach { raw ->
        val rawLine = raw.removePrefix("\uFEFF")
        if (rawLine.startsWith("#EXTINF:")) {
            val info = rawLine.substringAfter("#EXTINF:").substringAfter(',')
            val artists =
                info
                    .substringBefore(" - ")
                    .split(';')
            val title = info.substringAfter(" - ")

            out.add(
                Song(
                    song = SongEntity(id = "", title = title),
                    artists = artists.map { ArtistEntity("", it) },
                ),
            )
        }
    }
    return out
}

@HiltViewModel
class BackupRestoreViewModel
    @Inject
    constructor(
        val database: MusicDatabase,
    ) : ViewModel() {
        private val _backupRestoreProgress = MutableStateFlow<BackupRestoreProgressUi?>(null)
        val backupRestoreProgress: StateFlow<BackupRestoreProgressUi?> = _backupRestoreProgress.asStateFlow()

        /** Resultado da última restauração, para a tela de restauração sair do carregamento. */
        private val _restoreOutcome = MutableStateFlow<RestoreOutcome?>(null)
        val restoreOutcome: StateFlow<RestoreOutcome?> = _restoreOutcome.asStateFlow()

        private val _backupEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
        val backupEvent: SharedFlow<String> = _backupEvent.asSharedFlow()

        private fun emitProgress(
            title: String,
            step: String,
            percent: Int,
            indeterminate: Boolean,
        ) {
            _backupRestoreProgress.value =
                BackupRestoreProgressUi(
                    title = title,
                    step = step,
                    percent = percent.coerceIn(0, 100),
                    indeterminate = indeterminate,
                )
        }

        fun backup(
            context: Context,
            uri: Uri,
            categories: Set<BackupCategory>,
        ) {
            viewModelScope.launch(Dispatchers.IO) {
                val title = context.getString(R.string.backup_in_progress)
                try {
                    // Só "Conta" marcada também precisa do arquivo de preferências: é nele que ela fica.
                    val includePreferences = BackupCategory.SETTINGS in categories || BackupCategory.ACCOUNT in categories
                    val includeLibrary = BackupCategory.LIBRARY in categories
                    val dbFile = context.getDatabasePath(InternalDatabase.DB_NAME)

                    // Começa estimando 1 arquivo de banco até resolver os arquivos reais dentro de withFilesUnchanged.
                    var totalUnits = (if (includePreferences) 1 else 0) + (if (includeLibrary) 2 else 0)
                    var completedUnits = 0
                    var lastPercent = -1
                    var lastStep = ""

                    fun emit(
                        step: String,
                        unitFraction: Float = 0f,
                        indeterminate: Boolean = false,
                    ) {
                        val unitSpan = 100f / totalUnits.coerceAtLeast(1)
                        val p =
                            ((completedUnits + unitFraction.coerceIn(0f, 1f)) * unitSpan)
                                .roundToInt()
                                .coerceIn(0, 100)
                        if (p != lastPercent || step != lastStep) {
                            lastPercent = p
                            lastStep = step
                            emitProgress(
                                title = title,
                                step = step,
                                percent = p,
                                indeterminate = indeterminate,
                            )
                        }
                    }

                    context.applicationContext.contentResolver.openOutputStream(uri)?.use { outputStream ->
                        outputStream.buffered().zipOutputStream().use { zipStream ->
                            if (includePreferences) {
                                emit(context.getString(R.string.backup_step_export_settings), indeterminate = true)
                                zipStream.putNextEntry(ZipEntry(SETTINGS_XML_FILENAME))
                                writeSettingsToXml(context, zipStream, categories)
                                zipStream.closeEntry()
                                completedUnits++
                            }

                            if (includeLibrary) {
                                emit(context.getString(R.string.backup_step_checkpoint_database), indeterminate = true)
                                database.awaitIdle()
                                database.checkpoint()
                                completedUnits++

                                val buffer = ByteArray(BUFFER_SIZE)
                                database.withFilesUnchanged {
                                    // Resolvido após checkpoint e sob lock para evitar copiar arquivos recém-removidos ou vazios.
                                    // Sem o -shm: ele não guarda dados, e lê-lo com o banco aberto solta as travas POSIX do SQLite.
                                    val dbFiles =
                                        listOf(
                                            dbFile,
                                            dbFile.resolveSibling("${InternalDatabase.DB_NAME}-wal"),
                                            dbFile.resolveSibling("${InternalDatabase.DB_NAME}-journal"),
                                        ).filter { it.exists() && it.length() > 0L }
                                    totalUnits = (if (includePreferences) 1 else 0) + 1 + dbFiles.size.coerceAtLeast(1)
                                    dbFiles.forEach { file ->
                                        if (!file.exists() || file.length() <= 0L) return@forEach
                                        val fileSize = file.length().coerceAtLeast(1L)
                                        var bytesCopied = 0L
                                        emit(
                                            context.getString(R.string.backup_step_copying_file, file.name),
                                            unitFraction = 0f,
                                            indeterminate = false,
                                        )
                                        zipStream.putNextEntry(ZipEntry(file.name))
                                        FileInputStream(file).use { input ->
                                            while (true) {
                                                val read = input.read(buffer)
                                                if (read <= 0) break
                                                zipStream.write(buffer, 0, read)
                                                bytesCopied += read
                                                emit(
                                                    context.getString(R.string.backup_step_copying_file, file.name),
                                                    unitFraction = bytesCopied.toFloat() / fileSize.toFloat(),
                                                    indeterminate = false,
                                                )
                                            }
                                        }
                                        zipStream.closeEntry()
                                        completedUnits++
                                    }
                                }
                            }
                        }
                    } ?: throw IllegalStateException("Failed to open output stream")

                    val msg = context.getString(R.string.backup_create_success)
                    _backupEvent.tryEmit(msg)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                } catch (exception: Exception) {
                    reportException(exception)
                    val msg = exception.message ?: context.getString(R.string.backup_create_failed)
                    _backupEvent.tryEmit(msg)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                } finally {
                    _backupRestoreProgress.value = null
                }
            }
        }

        fun restore(
            context: Context,
            uri: Uri,
            categories: Set<BackupCategory>,
        ) {
            _restoreOutcome.value = null
            viewModelScope.launch(Dispatchers.IO) {
                val title = context.getString(R.string.restore_in_progress)
                try {
                    // Só "Conta" marcada também precisa do arquivo de preferências: é nele que ela fica.
                    val includePreferences = BackupCategory.SETTINGS in categories || BackupCategory.ACCOUNT in categories
                    val includeLibrary = BackupCategory.LIBRARY in categories
                    emitProgress(
                        title = title,
                        step = context.getString(R.string.restore_step_verifying),
                        percent = 0,
                        indeterminate = true,
                    )

                    if (!isSafeBackupUri(context, uri)) {
                        throw SecurityException("Invalid backup source URI")
                    }

                    val entryNames = ArrayList<String>()
                    var hasDb = false
                    context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.zipInputStream().use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                if (entryNames.size >= MAX_BACKUP_ENTRIES) {
                                    throw IOException("Backup archive has too many entries")
                                }
                                entryNames.add(entry.name)
                                if (entry.name == InternalDatabase.DB_NAME) hasDb = true
                                entry = zip.nextEntry
                            }
                        }
                    }
                    if (includeLibrary && !hasDb) throw IllegalStateException("Backup missing database")

                    val restoreEntries =
                        entryNames.filter { name ->
                            (includePreferences && (name == SETTINGS_XML_FILENAME || name == SETTINGS_FILENAME)) ||
                                (
                                    includeLibrary && (
                                        name == InternalDatabase.DB_NAME ||
                                            name == "${InternalDatabase.DB_NAME}-wal" ||
                                            name == "${InternalDatabase.DB_NAME}-journal"
                                    )
                                )
                        }

                    val totalUnits = 1 + (if (includeLibrary) 1 else 0) + restoreEntries.size
                    val unitSpan = 100f / totalUnits.coerceAtLeast(1)
                    var completedUnits = 0

                    fun emit(
                        step: String,
                        indeterminate: Boolean,
                    ) {
                        val p = (completedUnits * unitSpan).roundToInt().coerceIn(0, 100)
                        emitProgress(title = title, step = step, percent = p, indeterminate = indeterminate)
                    }

                    completedUnits++
                    // Nada do que está em uso é trocado antes de o backup ter sido lido inteiro e conferido.
                    val currentDbFile = context.getDatabasePath(InternalDatabase.DB_NAME)
                    val stagedDir = currentDbFile.resolveSibling(STAGING_DIR)
                    stagedDir.deleteRecursively()
                    check(stagedDir.mkdirs()) { "Could not create ${stagedDir.name}" }
                    val restoredPreferences = LinkedHashMap<Preferences.Key<*>, Any>()

                    var totalRestoredBytes = 0L
                    context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.zipInputStream().use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                val name = entry.name
                                if (name !in restoreEntries) {
                                    entry = zip.nextEntry
                                    continue
                                }
                                val remainingBudget = MAX_RESTORE_TOTAL_BYTES - totalRestoredBytes
                                when (name) {
                                    SETTINGS_XML_FILENAME -> {
                                        emit(context.getString(R.string.restore_step_restoring_settings), indeterminate = true)
                                        val xml = readBoundedBytes(zip, minOf(remainingBudget, MAX_SETTINGS_XML_BYTES.toLong()).toInt().coerceAtLeast(0))
                                        totalRestoredBytes += xml.size
                                        restoredPreferences += parseSettingsXml(xml.toString(Charsets.UTF_8))
                                    }

                                    SETTINGS_FILENAME -> {
                                        emit(context.getString(R.string.restore_step_restoring_settings), indeterminate = true)
                                        val legacySettings = stagedDir.resolve(SETTINGS_FILENAME)
                                        legacySettings.outputStream().use { out ->
                                            totalRestoredBytes += copyBounded(zip, out, minOf(remainingBudget, MAX_SETTINGS_XML_BYTES.toLong()))
                                        }
                                        restoredPreferences += readPreferencesFile(legacySettings)
                                    }

                                    InternalDatabase.DB_NAME,
                                    "${InternalDatabase.DB_NAME}-wal",
                                    "${InternalDatabase.DB_NAME}-journal",
                                    -> {
                                        emit(context.getString(R.string.restore_step_restoring_file, name), indeterminate = true)
                                        FileOutputStream(stagedDir.resolve(name)).use { out ->
                                            totalRestoredBytes += copyBounded(zip, out, remainingBudget)
                                        }
                                    }
                                }
                                completedUnits++
                                entry = zip.nextEntry
                            }
                        }
                    }

                    if (includeLibrary) {
                        when (inspectRestoredDatabase(stagedDir.resolve(InternalDatabase.DB_NAME))) {
                            RestoredDatabaseState.READY -> Unit
                            RestoredDatabaseState.DAMAGED -> throw IOException(context.getString(R.string.restore_corrupted))
                            RestoredDatabaseState.FROM_NEWER_APP -> throw IOException(context.getString(R.string.restore_newer_version))
                        }
                    }
                    if (restoredPreferences.isNotEmpty()) {
                        context.dataStore.edit { prefs -> prefs.restoreFrom(restoredPreferences, categories) }
                    }

                    if (includeLibrary) {
                        emit(context.getString(R.string.restore_step_stopping_playback), indeterminate = true)
                        runCatching { context.stopService(Intent(context, MusicService::class.java)) }
                        runCatching { database.awaitIdle() }
                        runCatching { database.checkpoint() }
                        runCatching { database.close() }
                        replaceDatabaseFiles(currentDbFile, stagedDir)
                        completedUnits++
                    }

                    emitProgress(
                        title = title,
                        step = context.getString(R.string.restore_step_restarting),
                        percent = 100,
                        indeterminate = true,
                    )

                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, R.string.restore_success, Toast.LENGTH_SHORT).show()
                    }

                    try {
                        PersistedQueueFile(context.filesDir).delete()
                    } catch (_: Exception) {
                    }

                    stagedDir.deleteRecursively()
                    _backupRestoreProgress.value = null
                    _restoreOutcome.value = RestoreOutcome.Success
                    context.restartApp()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                    val message = e.message ?: context.getString(R.string.restore_failed)
                    _restoreOutcome.value = RestoreOutcome.Failed(message)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                } finally {
                    // Guarda partes do backup, que podem ter credenciais.
                    context.getDatabasePath(InternalDatabase.DB_NAME).resolveSibling(STAGING_DIR).deleteRecursively()
                    _backupRestoreProgress.value = null
                }
            }
        }

        private suspend fun writeSettingsToXml(
            context: Context,
            outputStream: java.io.OutputStream,
            categories: Set<BackupCategory>,
        ) {
            val prefs =
                context.dataStore.data
                    .first()
                    .asMap()
            val serializer = android.util.Xml.newSerializer()
            serializer.setOutput(outputStream, "UTF-8")
            serializer.startDocument("UTF-8", true)
            serializer.startTag(null, "ArchiveTuneBackup")
            serializer.startTag(null, "Settings")

            for ((key, value) in prefs) {
                if (!belongsToBackup(key.name, categories)) continue
                val tagName =
                    when (value) {
                        is Boolean -> "boolean"
                        is Int -> "int"
                        is Long -> "long"
                        is Float -> "float"
                        is String -> "string"
                        is Set<*> -> "string-set"
                        else -> null
                    }
                if (tagName != null) {
                    serializer.startTag(null, tagName)
                    serializer.attribute(null, "name", key.name)
                    if (value is Set<*>) {
                        value.forEach { item ->
                            serializer.startTag(null, "item")
                            serializer.text(item.toString())
                            serializer.endTag(null, "item")
                        }
                    } else {
                        serializer.attribute(null, "value", value.toString())
                    }
                    serializer.endTag(null, tagName)
                }
            }

            serializer.endTag(null, "Settings")
            serializer.endTag(null, "ArchiveTuneBackup")
            serializer.endDocument()
            serializer.flush()
        }

        private fun normalizeCsvHeaderCell(value: String): String =
            value
                .trim()
                .trimStart('\uFEFF')
                .lowercase()
                .replace(" ", "")
                .replace("_", "")
                .replace("-", "")

        suspend fun importPlaylistFromCsv(
            context: Context,
            uri: Uri,
        ): ArrayList<Song> {
            val songs =
                withContext(Dispatchers.IO) {
                    val out = arrayListOf<Song>()

                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val reader = PushbackReader(InputStreamReader(stream, Charsets.UTF_8), 1)
                            val iterator = readCsvRecords(reader).iterator()
                            if (!iterator.hasNext()) return@use

                            val firstRecord = iterator.next()
                            val normalizedHeader = firstRecord.map(::normalizeCsvHeaderCell)

                            val titleIndex =
                                normalizedHeader.indexOfFirst { it == "title" || it == "tracktitle" || it == "songtitle" }
                            val artistIndex =
                                normalizedHeader.indexOfFirst { it == "artist" || it == "artists" || it == "artistname" }

                            val hasHeader = titleIndex >= 0 && artistIndex >= 0
                            val resolvedTitleIndex = if (hasHeader) titleIndex else 0
                            val resolvedArtistIndex = if (hasHeader) artistIndex else 1

                            fun addFromRecord(record: List<String>) {
                                val titleRaw = record.getOrNull(resolvedTitleIndex).orEmpty()
                                val artistRaw = record.getOrNull(resolvedArtistIndex).orEmpty()

                                val title = titleRaw.trim().trimStart('\uFEFF')
                                if (title.isBlank()) return

                                val artistStr = artistRaw.trim()
                                val artists =
                                    artistStr
                                        .split(';', '|')
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() }
                                        .map { ArtistEntity(id = "", name = it) }

                                out.add(
                                    Song(
                                        song = SongEntity(id = "", title = title),
                                        artists = if (artists.isEmpty()) listOf(ArtistEntity("", "")) else artists,
                                    ),
                                )
                            }

                            if (!hasHeader) {
                                addFromRecord(firstRecord)
                            }
                            while (iterator.hasNext()) {
                                addFromRecord(iterator.next())
                            }
                        }
                    }.onFailure {
                        reportException(it)
                    }

                    out
                }

            if (songs.isEmpty()) {
                withContext(Dispatchers.Main) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.import_no_songs_found),
                            Toast.LENGTH_SHORT,
                        ).show()
                }
            }

            return songs
        }

        suspend fun loadM3UOnline(
            context: Context,
            uri: Uri,
        ): ArrayList<Song> {
            val songs =
                withContext(Dispatchers.IO) {
                    val out = ArrayList<Song>()

                    runCatching {
                        context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                            val lines = stream.bufferedReader().readLines()
                            out.addAll(parseM3uLines(lines))
                        }
                    }.onFailure {
                        reportException(it)
                    }

                    out
                }

            if (songs.isEmpty()) {
                withContext(Dispatchers.Main) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.import_no_songs_found),
                            Toast.LENGTH_SHORT,
                        ).show()
                }
            }

            return songs
        }

        suspend fun validateBackup(
            context: Context,
            uri: Uri,
        ): BackupValidationResult =
            withContext(Dispatchers.IO) {
                try {
                    if (!isSafeBackupUri(context, uri)) {
                        return@withContext BackupValidationResult(
                            isValid = false,
                            availableCategories = emptySet(),
                            errorMessage = context.getString(R.string.restore_invalid_file),
                        )
                    }
                    val stream =
                        context.applicationContext.contentResolver.openInputStream(uri)
                    if (stream == null) {
                        return@withContext BackupValidationResult(
                            isValid = false,
                            availableCategories = emptySet(),
                            errorMessage = context.getString(R.string.restore_file_not_found),
                        )
                    }
                    stream.use { inputStream ->
                        val zipStream = inputStream.zipInputStream()
                        val entryNames = mutableSetOf<String>()
                        var parsedSettings: Map<Preferences.Key<*>, Any>? = null
                        zipStream.use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                if (entryNames.size >= MAX_BACKUP_ENTRIES) {
                                    return@withContext BackupValidationResult(
                                        isValid = false,
                                        availableCategories = emptySet(),
                                        errorMessage = context.getString(R.string.restore_corrupted),
                                    )
                                }
                                entryNames.add(entry.name)
                                when (entry.name) {
                                    SETTINGS_XML_FILENAME -> {
                                        val xmlBytes = readBoundedBytes(zip, MAX_SETTINGS_XML_BYTES)
                                        parsedSettings = runCatching {
                                            parseSettingsXml(xmlBytes.toString(Charsets.UTF_8))
                                        }.getOrNull()
                                    }
                                    SETTINGS_FILENAME -> {
                                        if (parsedSettings == null) {
                                            val tempFile = File.createTempFile("validate_prefs_", ".preferences_pb", context.cacheDir)
                                            try {
                                                val pbBytes = readBoundedBytes(zip, MAX_SETTINGS_XML_BYTES)
                                                tempFile.writeBytes(pbBytes)
                                                parsedSettings = runCatching { readPreferencesFile(tempFile) }.getOrNull()
                                            } finally {
                                                tempFile.delete()
                                            }
                                        }
                                    }
                                }
                                entry = zip.nextEntry
                            }
                        }
                        if (entryNames.isEmpty()) {
                            return@withContext BackupValidationResult(
                                isValid = false,
                                availableCategories = emptySet(),
                                errorMessage = context.getString(R.string.restore_invalid_file),
                            )
                        }
                        val categories =
                            detectBackupCategories(
                                entryNames = entryNames,
                                settingsEntries = parsedSettings,
                                dbPrefix = InternalDatabase.DB_NAME,
                            )
                        if (categories.isEmpty()) {
                            return@withContext BackupValidationResult(
                                isValid = false,
                                availableCategories = emptySet(),
                                errorMessage = context.getString(R.string.restore_missing_content),
                            )
                        }
                        BackupValidationResult(
                            isValid = true,
                            availableCategories = categories,
                            errorMessage = null,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                    BackupValidationResult(
                        isValid = false,
                        availableCategories = emptySet(),
                        errorMessage = context.getString(R.string.restore_corrupted),
                    )
                }
            }

        suspend fun inspectLocalDownloadsIntegrity(context: Context): LocalIntegrityReport =
            withContext(Dispatchers.IO) {
                val roots = buildList {
                    context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC)?.let { add(it) }
                    runCatching {
                        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MUSIC)
                    }.getOrNull()?.let { add(it) }
                }.distinctBy { it.absolutePath }
                var scanned = 0
                val zeros = mutableListOf<java.io.File>()
                val corrupts = mutableListOf<java.io.File>()
                val parts = mutableListOf<java.io.File>()
                roots.forEach { dir ->
                    val r = LocalLibraryIntegrityChecker.inspectDirectory(dir)
                    scanned += r.scannedAudioCount
                    zeros.addAll(r.zeroByteFiles)
                    corrupts.addAll(r.corruptHeaderFiles)
                    parts.addAll(r.orphanPartFiles)
                }
                LocalIntegrityReport(
                    scannedAudioCount = scanned,
                    zeroByteFiles = zeros,
                    corruptHeaderFiles = corrupts,
                    orphanPartFiles = parts,
                )
            }

        suspend fun cleanupLocalOrphanParts(files: List<java.io.File>): Int =
            withContext(Dispatchers.IO) {
                LocalLibraryIntegrityChecker.cleanupOrphanPartFiles(files)
            }

        companion object {
            const val SETTINGS_FILENAME = "settings.preferences_pb"
            const val SETTINGS_XML_FILENAME = "settings.xml"
            private const val BUFFER_SIZE = 64 * 1024
            private const val STAGING_DIR = "restore_staging"
            internal const val MAX_BACKUP_ENTRIES = 64
            internal const val MAX_SETTINGS_XML_BYTES = 4 * 1024 * 1024 // 4 MB
            internal const val MAX_RESTORE_TOTAL_BYTES = 256L * 1024 * 1024 // 256 MB

            internal fun isSafeBackupUri(
                context: Context,
                uri: Uri,
            ): Boolean {
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme == "content") return true
                if (scheme != "file") return false
                val path = uri.path ?: return false
                val canonicalTarget = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
                val privateRoot = runCatching { context.applicationInfo.dataDir?.let { File(it).canonicalPath } }.getOrNull()
                if (privateRoot != null && (canonicalTarget == privateRoot || canonicalTarget.startsWith("$privateRoot${File.separator}"))) {
                    return false
                }
                return true
            }

            internal fun copyBounded(
                input: InputStream,
                output: OutputStream,
                maxBytes: Long,
            ): Long {
                val buffer = ByteArray(BUFFER_SIZE)
                var copied = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    copied += read.toLong()
                    if (copied > maxBytes) {
                        throw IOException("Backup entry exceeds maximum allowed uncompressed size")
                    }
                    output.write(buffer, 0, read)
                }
                return copied
            }

            internal fun readBoundedBytes(
                input: InputStream,
                maxBytes: Int,
            ): ByteArray {
                val out = ByteArrayOutputStream()
                copyBounded(input, out, maxBytes.toLong())
                return out.toByteArray()
            }

            val ACCOUNT_PREF_KEYS: Set<String> =
                setOf(
                    "innerTubeCookie",
                    "visitorData",
                    "dataSyncId",
                    "poToken",
                    "poTokenGvs",
                    "poTokenPlayer",
                    "poTokenSourceUrl",
                    "webClientPoTokenEnabled",
                    "accountName",
                    "accountEmail",
                    "accountChannelHandle",
                    "useLoginForBrowse",
                    "lastfmSession",
                    "lastfmUsername",
                    "lastfmProvider",
                    "lastfmCustomEndpoint",
                    "lastfmApiKeyOverride",
                    "lastfmSecretOverride",
                    "listenbrainz_token",
                    "discordToken",
                    "discordUsername",
                    "discordName",
                    "proxyUsername",
                    "proxyPassword",
                    "spotify_sp_dc",
                    "spotify_sp_key",
                    "spotify_access_token",
                    "spotify_access_token_expires_at",
                    "spotify_account_name",
                    "spotify_account_avatar_url",
                    // Guarda o cookie de cada conta salva do YouTube.
                    SavedAccountsKey.name,
                    QobuzAppIdKey.name,
                    QobuzAppSecretKey.name,
                    QobuzUserAuthTokenKey.name,
                    MonochromeSessionTokenKey.name,
                    // O endereço e a chave de um servidor próprio nunca vão para backup sem criptografia.
                    CommunityCustomServerUrlKey.name,
                    CommunityCustomServerApiKeyKey.name,
                    OpenRouterApiKeyEncryptedKey.name,
                    GeminiApiKeyEncryptedKey.name,
                )
        }
    }

sealed interface RestoreOutcome {
    data object Success : RestoreOutcome

    data class Failed(val message: String) : RestoreOutcome
}
