/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Finding the file that is already on the phone, so a playlist does not download it again. */
class ExistingFlacLookupTest {
    @After
    fun tearDown() = unmockkAll()

    private fun flac(
        name: String,
        bits: Int,
        rate: Int,
    ): AudioEntry {
        val header = ByteArray(42)
        "fLaC".toByteArray().copyInto(header)
        header[18] = (rate shr 12).toByte()
        header[19] = (rate shr 4).toByte()
        header[20] = (((rate and 0x0F) shl 4) or (1 shl 1) or ((bits - 1) shr 4)).toByte()
        header[21] = (((bits - 1) and 0x0F) shl 4).toByte()
        return AudioEntry(name, 5_000_000L, mockk<Uri>()) { header.inputStream() }
    }

    @Test
    fun `the best copy is chosen when the folder has two`() {
        val entries =
            listOf(
                flac("This Charming Man - 2011 Remaster.flac", bits = 16, rate = 44_100),
                flac("This Charming Man - 2011 Remaster (1).flac", bits = 24, rate = 96_000),
            )
        val (entry, header) = DownloadStorage.findHealthyFlac(entries, "This Charming Man - 2011 Remaster")!!

        assertEquals("This Charming Man - 2011 Remaster (1).flac", entry.name)
        assertEquals(24, LibraryCheck.parseStreamInfo(header)?.bitsPerSample)
    }

    @Test
    fun `another version of the song is not taken`() {
        val entries = listOf(flac("This Charming Man (Live).flac", bits = 24, rate = 96_000))
        assertNull(DownloadStorage.findHealthyFlac(entries, "This Charming Man"))
    }

    @Test
    fun `the album folder is found with other capital letters`() {
        val rows =
            listOf(
                "Reunion.flac" to "Music/ZeroPlayer/M83/Hurry Up, We're Dreaming/",
                "Other.flac" to "Music/ZeroPlayer/M83/Hurry-Up, We're Dreaming/",
            )
        var row = -1
        val cursor =
            mockk<Cursor>(relaxed = true) {
                every { getColumnIndexOrThrow(any()) } answers {
                    when (firstArg<String>()) {
                        MediaStore.MediaColumns.DISPLAY_NAME -> 1
                        MediaStore.MediaColumns.RELATIVE_PATH -> 2
                        else -> 0
                    }
                }
                every { moveToNext() } answers { ++row < rows.size }
                every { getString(1) } answers { rows[row].first }
                every { getString(2) } answers { rows[row].second }
            }
        mockkStatic(MediaStore.Audio.Media::class, android.content.ContentUris::class)
        every { MediaStore.Audio.Media.getContentUri(any()) } returns mockk()
        every { android.content.ContentUris.withAppendedId(any(), any()) } returns mockk()
        val resolver = mockk<ContentResolver>()
        every { resolver.query(any(), any(), any<String>(), any(), any()) } returns cursor
        val context = mockk<Context> { every { contentResolver } returns resolver }

        val folder = AlbumFolder.MediaStoreFolder(context, "Music/ZeroPlayer/M83/Hurry up, We're Dreaming/", writable = true)

        assertEquals(listOf("Reunion.flac"), folder.entries().map { it.name })
    }
}
