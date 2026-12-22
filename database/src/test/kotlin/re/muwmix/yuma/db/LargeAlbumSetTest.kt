package re.muwmix.yuma.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import re.muwmix.yuma.constants.AlbumSortType
import re.muwmix.yuma.db.entities.AlbumEntity

/** Above SQLite's 999 parameters (Android 11 and older) the albums are picked in memory: same albums, same order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LargeAlbumSetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MusicDatabase

    @Before
    fun setUp() {
        context.deleteDatabase(InternalDatabase.DB_NAME)
        database = InternalDatabase.newInstance(context)
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(InternalDatabase.DB_NAME)
    }

    @Test
    fun largeSetKeepsTheOrderOfTheSmallOne() =
        runBlocking(Dispatchers.IO) {
            val albums =
                listOf(
                    AlbumEntity(id = "a", title = "Banana", year = 2001, songCount = 3, duration = 10),
                    AlbumEntity(id = "b", title = "abacate", year = null, songCount = 1, duration = 30),
                    AlbumEntity(id = "c", title = "Caju", year = 1999, songCount = 2, duration = 20),
                    AlbumEntity(id = "outside", title = "Outro", year = 2020, songCount = 9, duration = 90),
                )
            albums.forEach { database.insert(it) }
            val small = listOf("a", "b", "c")
            val large = small + List(1_500) { "missing$it" }

            AlbumSortType.entries.forEach { sortType ->
                listOf(true, false).forEach { descending ->
                    val expected = database.albumsByIds(small, sortType, descending).first().map { it.album.id }
                    val actual = database.albumsByIds(large, sortType, descending).first().map { it.album.id }
                    assertEquals("$sortType descending=$descending", expected, actual)
                }
            }
        }
}
