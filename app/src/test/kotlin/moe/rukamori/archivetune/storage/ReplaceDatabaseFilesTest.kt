/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReplaceDatabaseFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var db: File
    private lateinit var staged: File

    @Before
    fun setUp() {
        db = folder.newFile("song.db").apply { writeText("current") }
        staged = folder.newFolder("restore_staging")
    }

    /** SQLite would replay the old `-wal` over the restored database. */
    @Test
    fun sideFilesOfTheOldDatabaseDoNotSurviveTheRestore() {
        listOf("-wal", "-shm", "-journal").forEach { db.resolveSibling("song.db$it").writeText("old") }
        staged.resolve("song.db").writeText("restored")

        replaceDatabaseFiles(db, staged)

        assertEquals("restored", db.readText())
        listOf("-wal", "-shm", "-journal").forEach { assertFalse(it, db.resolveSibling("song.db$it").exists()) }
    }

    @Test
    fun walOfTheBackupIsRestoredWithItsDatabase() {
        staged.resolve("song.db").writeText("restored")
        staged.resolve("song.db-wal").writeText("restored wal")

        replaceDatabaseFiles(db, staged)

        assertEquals("restored wal", db.resolveSibling("song.db-wal").readText())
    }

    @Test
    fun currentDatabaseStaysWhenTheBackupHasNone() {
        assertThrows(IllegalStateException::class.java) { replaceDatabaseFiles(db, staged) }
        assertEquals("current", db.readText())
    }
}
