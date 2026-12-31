/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import re.muwmix.yuma.db.entities.SearchHistory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** How the app touches `song.db` outside Room: before opening it and while copying it to a backup. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MusicDatabaseFileAccessTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbFile: File = context.getDatabasePath(InternalDatabase.DB_NAME)

    private fun side(suffix: String) = File(dbFile.path + suffix)

    @Before
    @After
    fun clean() {
        context.deleteDatabase(InternalDatabase.DB_NAME)
        listOf("", "-wal", "-shm").forEach {
            side(it + InternalDatabase.UPGRADE_BACKUP_SUFFIX).delete()
            side(it + InternalDatabase.RESET_BACKUP_SUFFIX).delete()
        }
    }

    /** The state left on disk when Android kills the app: the last writes exist only in `-wal`. */
    private fun databaseOfAKilledApp(version: Int) {
        dbFile.parentFile!!.mkdirs()
        val flags = SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        val snapshot = listOf("", "-wal").associateWith { suffix -> File.createTempFile("snapshot", "db") to side(suffix) }
        SQLiteDatabase.openDatabase(dbFile.path, null, flags).use { db ->
            db.execSQL("CREATE TABLE song (id TEXT)")
            db.version = version
            db.execSQL("INSERT INTO song VALUES ('last write')")
            snapshot.values.forEach { (copy, original) -> original.copyTo(copy, overwrite = true) }
        }
        context.deleteDatabase(InternalDatabase.DB_NAME)
        snapshot.values.forEach { (copy, original) ->
            copy.copyTo(original, overwrite = true)
            copy.delete()
        }
        assertTrue(side("-wal").length() > 0)
    }

    private fun songsIn(file: File): List<String> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("SELECT id FROM song", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        }

    /**
     * Read-only, the last connection could not take the lock to fold the `-wal` into the database: SQLite
     * reported 3850 (EBADF) at every start and the `-wal` stayed behind.
     */
    @Test
    fun versionCheckClosesTheDatabaseCleanly() {
        databaseOfAKilledApp(version = CURRENT)

        InternalDatabase.backupBeforeUpgrade(context)

        assertFalse("pending WAL left behind", side("-wal").length() > 0)
        assertFalse(side(InternalDatabase.UPGRADE_BACKUP_SUFFIX).exists())
        assertEquals(listOf("last write"), songsIn(dbFile))
    }

    /**
     * At the current version the upgrade check copies nothing. The reset path used to take that as a
     * verified backup and delete the database with no copy at all.
     */
    @Test
    fun resetBackupCopiesADatabaseAlreadyAtTheCurrentVersion() {
        databaseOfAKilledApp(version = CURRENT)
        side(InternalDatabase.UPGRADE_BACKUP_SUFFIX).writeText("pre-upgrade backup")

        assertTrue(InternalDatabase.backupBeforeUpgrade(context, force = true, suffix = InternalDatabase.RESET_BACKUP_SUFFIX))

        assertEquals(listOf("last write"), songsIn(side(InternalDatabase.RESET_BACKUP_SUFFIX)))
        assertEquals("pre-upgrade backup", side(InternalDatabase.UPGRADE_BACKUP_SUFFIX).readText())
    }

    @Test
    fun upgradeBackupHasTheLastWritesAndNoSideFilesOfAnOlderBackup() {
        databaseOfAKilledApp(version = CURRENT - 1)
        side("-wal" + InternalDatabase.UPGRADE_BACKUP_SUFFIX).writeText("older backup")

        InternalDatabase.backupBeforeUpgrade(context)

        assertFalse(side("-wal" + InternalDatabase.UPGRADE_BACKUP_SUFFIX).exists())
        assertEquals(listOf("last write"), songsIn(side(InternalDatabase.UPGRADE_BACKUP_SUFFIX)))
    }

    @Test
    fun nothingIsWrittenWhileTheFilesAreBeingCopied() {
        val database = InternalDatabase.newInstance(context)
        try {
            val written = CountDownLatch(1)
            database.withFilesUnchanged {
                database.query {
                    insert(SearchHistory(query = "during the copy"))
                    written.countDown()
                }
                assertFalse(written.await(500, TimeUnit.MILLISECONDS))
            }
            assertTrue(written.await(10, TimeUnit.SECONDS))
        } finally {
            database.close()
        }
    }

    private companion object {
        const val CURRENT = InternalDatabase.SCHEMA_VERSION
    }
}
