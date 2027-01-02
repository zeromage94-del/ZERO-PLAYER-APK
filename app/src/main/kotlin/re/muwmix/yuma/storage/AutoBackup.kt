/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.InternalDatabase
import re.muwmix.yuma.download.FlacDownloaderEntryPoint
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/** [folder] nulo = desligado. [lastSuccessMs] é 0 enquanto nenhuma cópia ficou pronta. */
data class AutoBackupState(
    val folder: Uri? = null,
    val lastSuccessMs: Long = 0L,
    val lastFailed: Boolean = false,
)

/**
 * Cópia semanal da biblioteca e das configurações numa pasta escolhida pelo usuário. As contas ficam de fora: o
 * arquivo não é criptografado e a pasta pode ser lida por outros apps.
 */
object AutoBackup {
    private val FolderKey = stringPreferencesKey("autoBackupFolder")
    private val LastSuccessKey = longPreferencesKey("autoBackupLastSuccess")
    private val LastFailedKey = booleanPreferencesKey("autoBackupLastFailed")
    internal val PREFERENCE_NAMES = setOf(FolderKey.name, LastSuccessKey.name, LastFailedKey.name)

    internal val CATEGORIES = setOf(BackupCategory.LIBRARY, BackupCategory.SETTINGS)

    /** As cópias mais novas que ficam na pasta; as automáticas mais antigas são apagadas. */
    internal const val KEPT_COPIES = 4

    private const val WORK_NAME = "auto_backup"
    private const val DAYS_BETWEEN_COPIES = 7L
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val CopyName = Regex("ZeroPlayer_Auto_\\d{8}_\\d{4}\\.backup.*")
    private val CopyDate: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")

    fun state(context: Context): Flow<AutoBackupState> =
        context.dataStore.data
            .map { prefs ->
                AutoBackupState(
                    folder = prefs[FolderKey]?.takeIf { it.isNotBlank() }?.let(Uri::parse),
                    lastSuccessMs = prefs[LastSuccessKey] ?: 0L,
                    lastFailed = prefs[LastFailedKey] ?: false,
                )
            }.distinctUntilChanged()

    /** Liga com a pasta escolhida e já faz a primeira cópia. Devolve false se o Android não der acesso à pasta. */
    suspend fun enable(
        context: Context,
        folder: Uri,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val previous = state(appContext).first().folder
            try {
                appContext.contentResolver.takePersistableUriPermission(folder, ACCESS)
            } catch (e: SecurityException) {
                Timber.w(e, "Automatic backup folder refused")
                return@withContext false
            }
            if (previous != null && previous != folder) releaseAccess(appContext, previous)
            appContext.dataStore.edit {
                it[FolderKey] = folder.toString()
                it[LastFailedKey] = false
            }
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                PeriodicWorkRequestBuilder<AutoBackupWorker>(DAYS_BETWEEN_COPIES, TimeUnit.DAYS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
                    .build(),
            )
            true
        }

    /** Desliga; as cópias já feitas ficam na pasta. */
    suspend fun disable(context: Context) =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            WorkManager.getInstance(appContext).cancelUniqueWork(WORK_NAME)
            val folder = state(appContext).first().folder
            appContext.dataStore.edit {
                it.remove(FolderKey)
                it.remove(LastFailedKey)
            }
            if (folder != null) releaseAccess(appContext, folder)
        }

    internal suspend fun record(
        context: Context,
        succeededAtMs: Long?,
    ) {
        context.dataStore.edit {
            if (succeededAtMs != null) it[LastSuccessKey] = succeededAtMs
            it[LastFailedKey] = succeededAtMs == null
        }
    }

    internal fun copyName(at: LocalDateTime): String = "ZeroPlayer_Auto_${at.format(CopyDate)}.backup"

    /** Os nomes a apagar: só cópias automáticas, das mais antigas; nunca um backup feito à mão ou outro arquivo. */
    internal fun outdated(names: List<String>): List<String> =
        names.filter(CopyName::matches).sortedDescending().drop(KEPT_COPIES)

    /** A pasta dos downloads pode ser a mesma: aí o acesso continua sendo dela. */
    private suspend fun releaseAccess(
        context: Context,
        folder: Uri,
    ) {
        val downloads = context.dataStore.data.first()[re.muwmix.yuma.constants.DownloadLocationUriKey]
        if (downloads == folder.toString()) return
        try {
            context.contentResolver.releasePersistableUriPermission(folder, ACCESS)
        } catch (e: SecurityException) {
            Timber.w(e, "Automatic backup folder was already released")
        }
    }
}

class AutoBackupWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val folder = AutoBackup.state(applicationContext).first().folder ?: return@withContext Result.success()
            val draft = File(applicationContext.cacheDir, DRAFT_NAME)
            try {
                writeDraft(draft)
                publish(draft, folder)
                AutoBackup.record(applicationContext, succeededAtMs = System.currentTimeMillis())
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Automatic backup failed")
                if (runAttemptCount < MAX_RETRIES) return@withContext Result.retry()
                // A tela de backup mostra a falha; a próxima tentativa é na semana seguinte.
                AutoBackup.record(applicationContext, succeededAtMs = null)
                Result.failure()
            } finally {
                draft.delete()
            }
        }

    /** O backup fica pronto e conferido dentro do app antes de ir para a pasta. */
    private suspend fun writeDraft(draft: File) {
        val database = EntryPointAccessors.fromApplication(applicationContext, FlacDownloaderEntryPoint::class.java).database()
        draft.outputStream().use { writeBackup(applicationContext, database, it, AutoBackup.CATEGORIES) }
        ZipFile(draft).use { zip ->
            if (zip.getEntry(InternalDatabase.DB_NAME) == null) throw IOException("Backup without the library")
        }
    }

    private fun publish(
        draft: File,
        folder: Uri,
    ) {
        val directory = DocumentFile.fromTreeUri(applicationContext, folder)?.takeIf { it.canWrite() } ?: throw IOException("Backup folder is not available")
        val copy =
            directory.createFile("application/octet-stream", AutoBackup.copyName(LocalDateTime.now()))
                ?: throw IOException("Backup file could not be created")
        try {
            val output = applicationContext.contentResolver.openOutputStream(copy.uri) ?: throw IOException("Backup file could not be opened")
            output.use { target -> draft.inputStream().use { it.copyTo(target) } }
        } catch (e: Exception) {
            copy.delete()
            throw e
        }
        val files = directory.listFiles()
        val outdated = AutoBackup.outdated(files.mapNotNull { it.name }).toSet()
        files.filter { it.name in outdated }.forEach { it.delete() }
    }

    private companion object {
        const val DRAFT_NAME = "auto_backup.tmp"
        const val MAX_RETRIES = 3
    }
}
