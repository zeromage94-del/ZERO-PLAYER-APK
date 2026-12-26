package re.muwmix.yuma.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FlacMetadataWriterTest {
    private fun res(name: String): ByteArray =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("flac/$name")) { "fixture $name" }.readBytes()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(64) +
        byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    /** Lê (tipo, dados) de cada bloco e devolve também o deslocamento do primeiro quadro de áudio. */
    private fun blocks(flac: ByteArray): Pair<List<Pair<Int, ByteArray>>, Int> {
        var p = 4
        val out = mutableListOf<Pair<Int, ByteArray>>()
        while (true) {
            val last = (flac[p].toInt() and 0x80) != 0
            val type = flac[p].toInt() and 0x7F
            val len = ((flac[p + 1].toInt() and 0xFF) shl 16) or ((flac[p + 2].toInt() and 0xFF) shl 8) or (flac[p + 3].toInt() and 0xFF)
            out += type to flac.copyOfRange(p + 4, p + 4 + len)
            p += 4 + len
            if (last) break
        }
        return out to p
    }

    @Test
    fun `tags and cover are written and audio frames stay byte-identical`() {
        val src = res("tone_24bit.flac")
        val (srcBlocks, srcAudio) = blocks(src)
        val out = ByteArrayOutputStream()
        val result = FlacMetadataWriter.rewrite(
            ByteArrayInputStream(src), out,
            FlacMetadataWriter.Tags(
                title = "Song", artists = listOf("Main", "Guest"), album = "Album", date = "2021",
                isrc = "us-abc-21-00001", trackNumber = "3",
            ),
            jpeg,
        )
        val dst = out.toByteArray()
        val (dstBlocks, dstAudio) = blocks(dst)
        assertArrayEquals(srcBlocks.first().second, dstBlocks.first().second) // STREAMINFO intacto
        assertEquals(0, dstBlocks.first().first)
        assertArrayEquals(src.copyOfRange(srcAudio, src.size), dst.copyOfRange(dstAudio, dst.size)) // áudio idêntico
        val vc = FlacMetadataWriter.parseVorbisComment(dstBlocks.first { it.first == 4 }.second).second
        assertTrue("TITLE" to "Song" in vc)
        assertEquals(listOf("Main", "Guest"), vc.filter { it.first == "ARTIST" }.map { it.second })
        assertTrue("ISRC" to "USABC2100001" in vc)
        assertTrue("DATE" to "2021" in vc)
        assertTrue(dstBlocks.any { it.first == 6 })
        assertTrue(result.coverAdded)
        assertEquals(src.size - srcAudio, dst.size - dstAudio)
    }

    @Test
    fun `existing source tags are kept and only missing ones are filled`() {
        val src = res("tagged.flac")
        val out = ByteArrayOutputStream()
        val r = FlacMetadataWriter.rewrite(
            ByteArrayInputStream(src), out,
            FlacMetadataWriter.Tags(title = "Other", artists = listOf("Other"), album = "New Album"),
        )
        val vc = FlacMetadataWriter.parseVorbisComment(blocks(out.toByteArray()).first.first { it.first == 4 }.second).second
        assertEquals(listOf("Source Title"), vc.filter { it.first == "TITLE" }.map { it.second })
        assertEquals(listOf("Src Artist"), vc.filter { it.first == "ARTIST" }.map { it.second })
        assertTrue("ALBUM" to "New Album" in vc)
        assertEquals(listOf("ALBUM"), r.writtenKeys)
    }

    @Test
    fun `rewriting twice is stable and adds no second picture`() {
        val once = ByteArrayOutputStream().also {
            FlacMetadataWriter.rewrite(ByteArrayInputStream(res("tone_24bit.flac")), it, FlacMetadataWriter.Tags(title = "A"), jpeg)
        }.toByteArray()
        val twice = ByteArrayOutputStream().also {
            FlacMetadataWriter.rewrite(ByteArrayInputStream(once), it, FlacMetadataWriter.Tags(title = "A"), jpeg)
        }.toByteArray()
        assertEquals(1, blocks(twice).first.count { it.first == 6 })
        assertArrayEquals(once, twice)
    }

    @Test
    fun `non flac input is rejected so nothing is saved as flac`() {
        val mp4 = byteArrayOf(0, 0, 0, 0x20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) + ByteArray(64)
        assertEquals("m4a", FlacMetadataWriter.sniffContainer(mp4))
        try {
            FlacMetadataWriter.rewrite(ByteArrayInputStream(mp4), ByteArrayOutputStream(), FlacMetadataWriter.Tags(title = "x"))
            fail("deveria rejeitar")
        } catch (_: FlacMetadataWriter.InvalidFlacException) {
        }
    }

    @Test
    fun `truncated header is rejected`() {
        val src = res("tone_24bit.flac").copyOf(20)
        try {
            FlacMetadataWriter.rewrite(ByteArrayInputStream(src), ByteArrayOutputStream(), FlacMetadataWriter.Tags())
            fail("deveria rejeitar")
        } catch (_: Exception) {
        }
    }

    @Test
    fun `invalid isrc and blank values are not written`() {
        val c = FlacMetadataWriter.Tags(title = " ", isrc = "nope", artists = listOf("", "A", "A")).toComments()
        assertEquals(listOf("ARTIST" to "A"), c)
        assertFalse(c.any { it.first == "ISRC" })
    }

    @Test
    fun `embeds lyrics vorbis comment and converts ReplayGain to YouTube -14 LUFS alignment`() {
        val lrc = "[00:12.00] When you were here before"
        val out = ByteArrayOutputStream().also {
            FlacMetadataWriter.rewrite(
                ByteArrayInputStream(res("tone_24bit.flac")),
                it,
                FlacMetadataWriter.Tags(title = "Creep", lyrics = lrc),
            )
        }.toByteArray()
        val vc = blocks(out).first.first { it.first == 4 }.second
        val (_, comments) = FlacMetadataWriter.parseVorbisComment(vc)
        assertEquals(lrc, comments.firstOrNull { it.first == "LYRICS" }?.second)

        // -8 LUFS track -> ReplayGain -10.0 dB (target -18 LUFS) -> YouTube loudnessDb +6.0 dB (target -14 LUFS)
        assertEquals(6.0f, FlacMetadataWriter.replayGainToYoutubeLoudnessDb(-10.0f), 0.01f)
        // -20 LUFS quiet track -> ReplayGain +2.0 dB -> YouTube loudnessDb -6.0 dB
        assertEquals(-6.0f, FlacMetadataWriter.replayGainToYoutubeLoudnessDb(2.0f), 0.01f)
    }

    @Test
    fun `LibraryCheck classifies truncated FLAC whose size is far smaller than duration`() {
        // Synthetic valid STREAMINFO header: 44100 Hz, 2ch, 16-bit, totalSamples = 44100 * 240s (4 min)
        val header = ByteArray(42)
        header[0] = 'f'.code.toByte(); header[1] = 'L'.code.toByte(); header[2] = 'a'.code.toByte(); header[3] = 'C'.code.toByte()
        header[4] = 0x00 // STREAMINFO
        val sr = 44100
        val ch = 1 // 2 channels - 1
        val bps = 15 // 16-bit - 1
        val total = 44100L * 240L
        val o = 18
        header[o] = ((sr ushr 12) and 0xFF).toByte()
        header[o + 1] = ((sr ushr 4) and 0xFF).toByte()
        header[o + 2] = (((sr and 0x0F) shl 4) or (ch shl 1) or ((bps ushr 4) and 0x01)).toByte()
        header[o + 3] = (((bps and 0x0F) shl 4) or ((total ushr 32) and 0x0FL).toInt()).toByte()
        header[o + 4] = ((total ushr 24) and 0xFF).toByte()
        header[o + 5] = ((total ushr 16) and 0xFF).toByte()
        header[o + 6] = ((total ushr 8) and 0xFF).toByte()
        header[o + 7] = (total and 0xFF).toByte()

        // 500 KB for a 4-minute 16-bit FLAC (~2 KB/s) -> TRUNCATED
        assertEquals(LibraryCheck.Problem.TRUNCATED, LibraryCheck.classify(500_000L, header))
        // 25 MB for a 4-minute 16-bit FLAC (~104 KB/s) -> OK
        assertEquals(LibraryCheck.Problem.OK, LibraryCheck.classify(25_000_000L, header))
    }

    @Test
    fun `readPictureBytes extracts embedded FLAC cover directly from header without decoding audio`() {
        val tagged = ByteArrayOutputStream().also {
            FlacMetadataWriter.rewrite(
                ByteArrayInputStream(res("tone_24bit.flac")),
                it,
                FlacMetadataWriter.Tags(title = "CoverTest"),
                jpeg,
            )
        }.toByteArray()
        val extracted = FlacMetadataWriter.readPictureBytes(ByteArrayInputStream(tagged))
        assertArrayEquals(jpeg, extracted)
    }

    @Test
    fun `readScanMetadata extracts streamInfo, lyrics and cover in a single pass`() {
        val lrc = "[00:05.00] Hello world"
        val tagged = ByteArrayOutputStream().also {
            FlacMetadataWriter.rewrite(
                ByteArrayInputStream(res("tone_24bit.flac")),
                it,
                FlacMetadataWriter.Tags(title = "ScanTest", lyrics = lrc),
                jpeg,
            )
        }.toByteArray()

        val withPic = FlacMetadataWriter.readScanMetadata(ByteArrayInputStream(tagged), extractPicture = true)
        assertTrue(withPic != null)
        assertEquals(24, withPic!!.streamInfo?.bitsPerSample)
        assertEquals(lrc, withPic.lyrics)
        assertArrayEquals(jpeg, withPic.pictureBytes)

        val withoutPic = FlacMetadataWriter.readScanMetadata(ByteArrayInputStream(tagged), extractPicture = false)
        assertTrue(withoutPic != null)
        assertEquals(24, withoutPic!!.streamInfo?.bitsPerSample)
        assertEquals(lrc, withoutPic.lyrics)
        assertEquals(null, withoutPic.pictureBytes)
    }

    @Test
    fun `malformed flac claiming excessive total metadata is rejected before OOM`() {
        // STREAMINFO (34 bytes) + dois blocos PADDING declarando 15 MB cada (30 MB > teto de 24 MB).
        val bos = ByteArrayOutputStream()
        bos.write(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()))
        // Bloco 0: STREAMINFO (not last, len = 34)
        bos.write(byteArrayOf(0x00, 0x00, 0x00, 34))
        bos.write(ByteArray(34))
        // Bloco 1: PADDING declarando 15 MB (0xE66666 = 15,099,494 bytes) mas com stream vazio após header
        // Primeiro bloco passa do limite individual apenas se > 16 MB; dois blocos de 13 MB passam do teto agregado de 24 MB.
        // Para testar sem alocar 13 MB no teste, usamos um bloco de 16 MB + 1 byte (0xFF_FF_FF = 16,777,215 > 16,777,216? Não, 0xFFFFFF = 16MB - 1).
        // Portanto escrevemos um bloco de 16MB-1 que falharia no EOF se tentasse ler? Não: testamos dois blocos onde o 2º excede 24 MB
        // usando um InputStream sintético que entrega zeros sob demanda até estourar o limite agregado antes de alocar o 2º bloco.
        val blockLen = 13 * 1024 * 1024 // 13 MB cada; 2 * 13 MB = 26 MB > 24 MB
        val header1 = byteArrayOf(0x01, ((blockLen ushr 16) and 0xFF).toByte(), ((blockLen ushr 8) and 0xFF).toByte(), (blockLen and 0xFF).toByte())
        val header2 = byteArrayOf(0x81.toByte(), ((blockLen ushr 16) and 0xFF).toByte(), ((blockLen ushr 8) and 0xFF).toByte(), (blockLen and 0xFF).toByte())
        val prefix = bos.toByteArray()
        val syntheticStream = object : java.io.InputStream() {
            private var pos = 0L
            private val h1End = prefix.size + 4L
            private val b1End = h1End + blockLen
            private val h2End = b1End + 4L

            override fun read(): Int {
                val b = ByteArray(1)
                return if (read(b, 0, 1) == -1) -1 else (b[0].toInt() and 0xFF)
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos < prefix.size) {
                    val n = minOf(len, (prefix.size - pos).toInt())
                    System.arraycopy(prefix, pos.toInt(), b, off, n)
                    pos += n
                    return n
                }
                if (pos < h1End) {
                    val n = minOf(len, (h1End - pos).toInt())
                    System.arraycopy(header1, (pos - prefix.size).toInt(), b, off, n)
                    pos += n
                    return n
                }
                if (pos < b1End) {
                    val n = minOf(len.toLong(), b1End - pos).toInt()
                    java.util.Arrays.fill(b, off, off + n, 0.toByte())
                    pos += n
                    return n
                }
                if (pos < h2End) {
                    val n = minOf(len, (h2End - pos).toInt())
                    System.arraycopy(header2, (pos - b1End).toInt(), b, off, n)
                    pos += n
                    return n
                }
                return -1
            }
        }

        try {
            FlacMetadataWriter.rewrite(syntheticStream, ByteArrayOutputStream(), FlacMetadataWriter.Tags(title = "Test"))
            fail("Expected InvalidFlacException for metadata exceeding aggregate cap")
        } catch (e: FlacMetadataWriter.InvalidFlacException) {
            assertTrue(e.message.orEmpty().contains("limite", ignoreCase = true))
        }
    }
}
