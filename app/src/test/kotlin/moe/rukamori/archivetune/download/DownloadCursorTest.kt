/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadCursor
import androidx.media3.exoplayer.offline.DownloadIndex
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/** P2-10: the download index cursor stayed open. */
class DownloadCursorTest {
    private val cursor = mockk<DownloadCursor>(relaxed = true)
    private val index = mockk<DownloadIndex> { every { getDownloads(*anyIntVararg()) } returns cursor }

    @Test
    fun cursorIsClosedAfterReadingEveryDownload() {
        val downloads = List(2) { mockk<Download>() }
        every { cursor.moveToNext() } returnsMany listOf(true, true, false)
        every { cursor.download } returnsMany downloads
        val read = mutableListOf<Download>()

        index.forEachDownload { read += it }

        assertEquals(downloads, read)
        verify(exactly = 1) { cursor.close() }
    }

    @Test
    fun cursorIsClosedWhenReadingFails() {
        every { cursor.moveToNext() } returns true
        every { cursor.download } answers { throw IOException("disk") }

        assertThrows(IOException::class.java) { index.forEachDownload { } }
        verify(exactly = 1) { cursor.close() }
    }
}
