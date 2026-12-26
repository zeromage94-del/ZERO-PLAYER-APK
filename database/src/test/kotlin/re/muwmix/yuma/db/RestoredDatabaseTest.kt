package re.muwmix.yuma.db

import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The database of a backup is checked before it takes the place of the library in use. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RestoredDatabaseTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun database(
        name: String,
        version: Int,
    ): File {
        val file = folder.root.resolve(name)
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE song (id TEXT)")
            repeat(2_000) { db.execSQL("INSERT INTO song VALUES ('song number $it with some text to fill the pages')") }
            db.version = version
        }
        return file
    }

    @Test
    fun `a healthy database of this version or older is accepted`() {
        assertEquals(RestoredDatabaseState.READY, inspectRestoredDatabase(database("same.db", 42), 42))
        assertEquals(RestoredDatabaseState.READY, inspectRestoredDatabase(database("older.db", 30), 42))
    }

    @Test
    fun `a database of a newer app is refused`() {
        assertEquals(RestoredDatabaseState.FROM_NEWER_APP, inspectRestoredDatabase(database("newer.db", 43), 42))
    }

    @Test
    fun `damaged or foreign files are refused and never deleted`() {
        val text = folder.newFile("text.db").apply { writeText("this is not a database ".repeat(500)) }
        val empty = folder.newFile("empty.db")
        val cut = database("cut.db", 42)
        cut.writeBytes(cut.readBytes().let { it.copyOf(it.size / 2) })
        listOf(text, empty, cut).forEach { file ->
            assertEquals(file.name, RestoredDatabaseState.DAMAGED, inspectRestoredDatabase(file, 42))
            assertTrue(file.name, file.exists())
        }
    }
}
