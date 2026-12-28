package re.muwmix.yuma.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.ui.utils.orYouTubeCover

/** Songs that swapped FLAC for Opus were stored without a cover, and the player showed the app logo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MissingYouTubeCoverTest {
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
    fun onlyYouTubeSongsWithoutCoverAreFilled() =
        runBlocking(Dispatchers.IO) {
            listOf(
                SongEntity(id = "9qk2X1T3znM", title = "Sem capa"),
                SongEntity(id = "a_c-EfGhIjK", title = "Capa vazia", thumbnailUrl = ""),
                SongEntity(id = "MEfiHaExvf8", title = "Com capa", thumbnailUrl = "https://capa/1.jpg"),
                SongEntity(id = "LocalFile01", title = "Do aparelho", isLocal = true),
                SongEntity(id = "spotify:abc", title = "Do Spotify"),
            ).forEach { database.insert(it) }

            assertEquals(2, database.fillMissingYouTubeCovers())

            suspend fun cover(id: String) = database.song(id).first()?.song?.thumbnailUrl
            // The database and the player must agree on the address, or the cover would load twice.
            assertEquals(null.orYouTubeCover("9qk2X1T3znM"), cover("9qk2X1T3znM"))
            assertEquals("".orYouTubeCover("a_c-EfGhIjK"), cover("a_c-EfGhIjK"))
            assertEquals("https://capa/1.jpg", cover("MEfiHaExvf8"))
            assertNull(cover("LocalFile01"))
            assertNull(cover("spotify:abc"))
        }

    @Test
    fun coverIsOnlyInventedForYouTubeIds() {
        assertEquals("https://i.ytimg.com/vi/9qk2X1T3znM/maxresdefault.jpg", null.orYouTubeCover("9qk2X1T3znM"))
        assertEquals("https://capa/1.jpg", "https://capa/1.jpg".orYouTubeCover("9qk2X1T3znM"))
        assertNull(null.orYouTubeCover("spotify:4uLU6hMCjMI75M1A2tKUQC"))
        assertNull(null.orYouTubeCover("content://media/1"))
    }
}
