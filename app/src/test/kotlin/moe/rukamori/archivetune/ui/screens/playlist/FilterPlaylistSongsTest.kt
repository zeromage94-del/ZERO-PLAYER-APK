/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.playlist

import moe.rukamori.archivetune.innertube.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterPlaylistSongsTest {
    private val songs =
        listOf("Revenga", "B.Y.O.B.").map {
            SongItem(id = it, title = it, artists = emptyList(), thumbnail = "")
        }

    @Test
    fun `a space left by the keyboard does not hide the song`() {
        assertEquals(listOf("Revenga"), filterPlaylistSongs(songs, "Revenga ").map { it.second.title })
    }

    @Test
    fun `only spaces keep the whole list`() {
        assertEquals(2, filterPlaylistSongs(songs, "  ").size)
    }
}
