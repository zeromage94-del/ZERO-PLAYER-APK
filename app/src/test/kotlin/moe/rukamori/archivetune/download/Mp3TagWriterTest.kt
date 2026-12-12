package moe.rukamori.archivetune.download

import moe.rukamori.archivetune.flaccore.streaming.FlacTrackInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class Mp3TagWriterTest {
    private val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0xE0.toByte(), 0x64) + ByteArray(500) { it.toByte() }
    private val jpeg =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(40_000) { 0xFF.toByte() }

    private fun write(
        source: ByteArray,
        tags: FlacMetadataWriter.Tags,
        cover: ByteArray? = null,
    ) = ByteArrayOutputStream().also { Mp3TagWriter.write(source.inputStream(), it, tags, cover) }.toByteArray()

    /** Lê a etiqueta como um player leria: quadros por id e o que vem depois dela. */
    private fun read(mp3: ByteArray): Pair<Map<String, ByteArray>, ByteArray> {
        assertEquals("ID3", String(mp3, 0, 3, Charsets.ISO_8859_1))
        val end = 10 + (6..9).fold(0) { size, i -> (size shl 7) or mp3[i].toInt() }
        val frames = LinkedHashMap<String, ByteArray>()
        var p = 10
        while (p < end) {
            val size = (p + 4..p + 7).fold(0) { n, i -> (n shl 8) or (mp3[i].toInt() and 0xFF) }
            frames[String(mp3, p, 4, Charsets.US_ASCII)] = mp3.copyOfRange(p + 10, p + 10 + size)
            p += 10 + size
        }
        assertEquals(end, p)
        return frames to mp3.copyOfRange(end, mp3.size)
    }

    private fun ByteArray.text() = String(this, 1, size - 1, Charsets.UTF_16)

    @Test
    fun tagsAndCoverAreAddedAndTheAudioStaysIdentical() {
        val tags =
            FlacMetadataWriter.Tags(
                title = "Coração 青",
                artists = listOf("AC/DC", "Convidado"),
                album = "Álbum",
                albumArtist = "AC/DC",
                date = "2001-07-30",
                trackNumber = "3",
                isrc = "USWB10003085",
            )

        val (frames, rest) = read(write(audio, tags, jpeg))

        assertArrayEquals(audio, rest)
        assertEquals("Coração 青", frames.getValue("TIT2").text())
        assertEquals("AC/DC, Convidado", frames.getValue("TPE1").text())
        assertEquals("Álbum", frames.getValue("TALB").text())
        assertEquals("2001", frames.getValue("TYER").text())
        assertEquals("3", frames.getValue("TRCK").text())
        assertEquals("USWB10003085", frames.getValue("TSRC").text())
        assertArrayEquals(jpeg, frames.getValue("APIC").let { it.copyOfRange(it.size - jpeg.size, it.size) })
    }

    @Test
    fun aFileThatAlreadyHasATagOrNothingToWriteIsCopiedAsItIs() {
        val tagged = "ID3".toByteArray() + ByteArray(7) + audio
        assertArrayEquals(tagged, write(tagged, FlacMetadataWriter.Tags(title = "x")))
        assertArrayEquals(audio, write(audio, FlacMetadataWriter.Tags()))
    }

    @Test
    fun theTrackNumberOfAnotherAlbumIsNotUsed() {
        val info = FlacTrackInfo("The Album (Deluxe)", 7, 2, "1999-01-02", "Rock", "USWB10003085")

        val same = FlacMetadataWriter.Tags(title = "t", album = "The Album").completedWith(info)
        assertEquals(listOf("7", "2", "1999-01-02"), listOf(same.trackNumber, same.discNumber, same.date))

        val other = FlacMetadataWriter.Tags(title = "t", album = "Greatest Hits").completedWith(info)
        assertNull(other.trackNumber)
        assertNull(other.date)
        assertEquals("Greatest Hits", other.album)
        assertEquals("Rock", other.genre)
        assertEquals("USWB10003085", other.isrc)
    }
}
