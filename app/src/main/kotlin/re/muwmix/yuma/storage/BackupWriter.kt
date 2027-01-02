/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.storage

import android.content.Context
import kotlinx.coroutines.flow.first
import re.muwmix.yuma.R
import re.muwmix.yuma.db.InternalDatabase
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.extensions.zipOutputStream
import re.muwmix.yuma.utils.dataStore
import java.io.FileInputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import kotlin.math.roundToInt

private const val BUFFER_SIZE = 64 * 1024

/** Escreve um backup com as [categories] em [output]. O feito à mão e o automático saem daqui, iguais. */
internal suspend fun writeBackup(
    context: Context,
    database: MusicDatabase,
    output: OutputStream,
    categories: Set<BackupCategory>,
    onProgress: (step: String, percent: Int, indeterminate: Boolean) -> Unit = { _, _, _ -> },
) {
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
        val percent = ((completedUnits + unitFraction.coerceIn(0f, 1f)) * unitSpan).roundToInt().coerceIn(0, 100)
        if (percent != lastPercent || step != lastStep) {
            lastPercent = percent
            lastStep = step
            onProgress(step, percent, indeterminate)
        }
    }

    output.buffered().zipOutputStream().use { zipStream ->
        if (includePreferences) {
            emit(context.getString(R.string.backup_step_export_settings), indeterminate = true)
            zipStream.putNextEntry(ZipEntry(BackupRestoreViewModel.SETTINGS_XML_FILENAME))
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
                    val step = context.getString(R.string.backup_step_copying_file, file.name)
                    var bytesCopied = 0L
                    emit(step)
                    zipStream.putNextEntry(ZipEntry(file.name))
                    FileInputStream(file).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zipStream.write(buffer, 0, read)
                            bytesCopied += read
                            emit(step, unitFraction = bytesCopied.toFloat() / fileSize.toFloat())
                        }
                    }
                    zipStream.closeEntry()
                    completedUnits++
                }
            }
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
