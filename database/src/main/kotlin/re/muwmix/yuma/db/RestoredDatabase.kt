/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.db

import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import java.io.File

enum class RestoredDatabaseState { READY, DAMAGED, FROM_NEWER_APP }

/**
 * Confere o banco do backup antes de ele tomar o lugar do atual. Um arquivo danificado seria apagado pelo Android
 * na primeira abertura, e um de versão mais nova do app não abre nesta: nos dois casos a biblioteca atual já teria
 * sido trocada. Fechar a conexão também junta o `-wal` do backup ao arquivo principal.
 */
fun inspectRestoredDatabase(
    file: File,
    supportedVersion: Int = InternalDatabase.SCHEMA_VERSION,
): RestoredDatabaseState =
    try {
        SQLiteDatabase
            .openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                // O tratador padrão apagaria o arquivo; aqui basta recusá-lo.
                { },
            ).use { db ->
                val healthy =
                    db.rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0).equals("ok", ignoreCase = true) }
                when {
                    !healthy || db.version <= 0 -> RestoredDatabaseState.DAMAGED
                    db.version > supportedVersion -> RestoredDatabaseState.FROM_NEWER_APP
                    else -> RestoredDatabaseState.READY
                }
            }
    } catch (_: SQLException) {
        RestoredDatabaseState.DAMAGED
    }
