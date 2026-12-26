/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.db.entities.SearchHistory
import re.muwmix.yuma.extensions.toSQLiteQuery
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Writes nobody waits for: an SQLite error in them used to reach the thread's handler and close the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MusicDatabaseBackgroundWriteTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val uncaught = LinkedBlockingQueue<Throwable>()
    private val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    private lateinit var database: MusicDatabase

    /** Neither the playlist nor the song exists, so the foreign keys refuse it. */
    private val orphan = PlaylistSongMap(playlistId = "deleted playlist", songId = "deleted song")

    @Before
    fun open() {
        context.deleteDatabase(InternalDatabase.DB_NAME)
        database = InternalDatabase.newInstance(context)
        Thread.setDefaultUncaughtExceptionHandler { _, error -> uncaught.add(error) }
    }

    @After
    fun close() {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        database.close()
        context.deleteDatabase(InternalDatabase.DB_NAME)
    }

    private fun searches(): Int = database.raw("SELECT * FROM search_history".toSQLiteQuery())

    @Test
    fun aRefusedWriteDoesNotCloseTheApp() {
        database.query { insert(orphan) }

        assertNull(uncaught.poll(1, TimeUnit.SECONDS))
    }

    @Test
    fun aRefusedTransactionIsRolledBackAndTheNextOneStillRuns() {
        database.transaction {
            insert(SearchHistory(query = "same transaction as the refused write"))
            insert(orphan)
        }
        database.transaction { insert(SearchHistory(query = "next")) }

        assertNull(uncaught.poll(1, TimeUnit.SECONDS))
        runBlocking { database.awaitIdle() }
        assertEquals(1, searches())
    }
}
