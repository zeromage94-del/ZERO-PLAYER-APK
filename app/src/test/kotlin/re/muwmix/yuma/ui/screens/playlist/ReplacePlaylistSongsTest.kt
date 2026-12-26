/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.PlaylistPage

class ReplacePlaylistSongsTest {
    private val written = mutableListOf<PlaylistSongMap>()
    private val database =
        mockk<MusicDatabase>(relaxed = true) {
            coEvery { withTransaction(any<suspend MusicDatabase.() -> Any?>()) } coAnswers {
                firstArg<suspend MusicDatabase.() -> Any?>().invoke(this@mockk)
            }
            every { insert(capture(written)) } returns Unit
        }

    private fun page(isComplete: Boolean) =
        PlaylistPage(
            playlist = mockk<PlaylistItem>(),
            songs =
                listOf("Revenga", "B.Y.O.B.").map {
                    SongItem(id = it, title = it, artists = emptyList(), thumbnail = "", setVideoId = "set $it")
                },
            songsContinuation = null,
            continuation = null,
            isComplete = isComplete,
        )

    /** A continuation page that failed used to shrink the playlist to the songs read before it. */
    @Test
    fun `a list cut short does not touch the playlist`() =
        runBlocking {
            assertFalse(replacePlaylistSongs(database, "local", page(isComplete = false)))

            verify(exactly = 0) { database.clearPlaylist(any()) }
            assertTrue(written.isEmpty())
        }

    @Test
    fun `a list read to the end replaces the playlist in its order`() =
        runBlocking {
            assertTrue(replacePlaylistSongs(database, "local", page(isComplete = true)))

            verify(exactly = 1) { database.clearPlaylist("local") }
            assertEquals(listOf("Revenga" to 0, "B.Y.O.B." to 1), written.map { it.songId to it.position })
            assertEquals(listOf("set Revenga", "set B.Y.O.B."), written.map { it.setVideoId })
        }
}
