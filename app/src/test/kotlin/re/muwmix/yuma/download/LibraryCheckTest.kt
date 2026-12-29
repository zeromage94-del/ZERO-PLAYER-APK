package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCheckTest {
    private fun streamInfo(rate: Int, bits: Int, channels: Int, total: Long): ByteArray {
        val h = ByteArray(42)
        "fLaC".forEachIndexed { i, c -> h[i] = c.code.toByte() }
        h[4] = 0x80.toByte() // último bloco, tipo 0 = STREAMINFO
        h[7] = 34
        val o = 18
        h[o] = (rate shr 12).toByte()
        h[o + 1] = (rate shr 4).toByte()
        h[o + 2] = (((rate and 0x0F) shl 4) or ((channels - 1) shl 1) or ((bits - 1) shr 4)).toByte()
        h[o + 3] = ((((bits - 1) and 0x0F) shl 4) or ((total shr 32).toInt() and 0x0F)).toByte()
        h[o + 4] = (total shr 24).toByte()
        h[o + 5] = (total shr 16).toByte()
        h[o + 6] = (total shr 8).toByte()
        h[o + 7] = total.toByte()
        return h
    }

    @Test
    fun `mesma faixa ignora acento caixa e feat`() {
        assertTrue(LibraryCheck.sameTrack("Coração (feat. Fulano)", "coracao"))
        assertTrue(LibraryCheck.sameTrack("Song ft. Someone", "Song"))
    }

    @Test
    fun `remaster e ao vivo sao faixas diferentes`() {
        assertFalse(LibraryCheck.sameTrack("Song - Remastered 2011", "Song"))
        assertFalse(LibraryCheck.sameTrack("Song (Ao Vivo)", "Song"))
        assertTrue(LibraryCheck.sameTrack("Song (Live)", "Song (Ao Vivo)"))
    }

    @Test
    fun `partes e reprises sao faixas diferentes`() {
        val files = listOf("Shine On You Crazy Diamond (Pts. VI-IX).flac", "Sgt. Pepper's (Reprise).flac")
        assertNull(LibraryCheck.findExisting("Shine On You Crazy Diamond (Pts. I-V)", files))
        assertNull(LibraryCheck.findExisting("Sgt. Pepper's", files))
        assertFalse(LibraryCheck.sameTrack("Another Brick in the Wall (Part 1)", "Another Brick in the Wall (Part 2)"))
        assertTrue(LibraryCheck.sameTrack("Shine On You Crazy Diamond (Parts 1-5)", "Shine On You Crazy Diamond (Pts. I-V)"))
        assertTrue(LibraryCheck.sameTrack("Song (Official Video)", "Song"))
        assertTrue(LibraryCheck.sameTrack("Song (part. Fulano)", "Song (1)"))
        assertEquals(0, LibraryCheck.duplicateGroups(listOf("a/Song (Pt. 1).flac", "a/Song (Pt. 2).flac")).size)
    }

    @Test
    fun `encontra arquivo existente equivalente`() {
        val files = listOf("capa.jpg", "Coracao.flac", "Outra.flac")
        assertEquals("Coracao.flac", LibraryCheck.findExisting("Coração", files))
        assertNull(LibraryCheck.findExisting("Coração (Ao Vivo)", files))
    }

    @Test
    fun `le streaminfo 24 bit 96 khz`() {
        val info = LibraryCheck.parseStreamInfo(streamInfo(96000, 24, 2, 96000L * 200))
        assertNotNull(info)
        assertEquals(96000, info!!.sampleRate)
        assertEquals(24, info.bitsPerSample)
        assertEquals(2, info.channels)
        assertEquals(200.0, info.seconds, 0.01)
    }

    @Test
    fun `classifica arquivos quebrados`() {
        val ok = streamInfo(44100, 16, 2, 44100L * 180)
        assertEquals(LibraryCheck.Problem.OK, LibraryCheck.classify(5_000_000, ok))
        assertEquals(LibraryCheck.Problem.EMPTY, LibraryCheck.classify(0, ok))
        assertEquals(LibraryCheck.Problem.TOO_SMALL, LibraryCheck.classify(1000, ok))
        assertEquals(LibraryCheck.Problem.NOT_FLAC, LibraryCheck.classify(5_000_000, "ID3\u0004".toByteArray() + ByteArray(40)))
    }

    @Test
    fun `agrupa duplicatas na mesma pasta`() {
        val groups = LibraryCheck.duplicateGroups(
            listOf("A/B/Coracao.flac", "A/B/Coração (feat. X).flac", "A/B/Coração (Ao Vivo).flac", "A/C/Coracao.flac"),
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].size)
    }

    @Test
    fun `qualidade existente suficiente evita novo download`() {
        val cd = LibraryCheck.FlacInfo(44100, 16, 2, 1)
        assertTrue(LibraryCheck.existingIsAdequate(cd, 16, 44100))
        assertFalse(LibraryCheck.existingIsAdequate(cd, 24, 96000))
        assertFalse(LibraryCheck.existingIsAdequate(null, 16, 44100))
    }

    @Test
    fun `faixa que so existe em 16 bits nao e baixada de novo`() {
        val cd = LibraryCheck.FlacInfo(44100, 16, 2, 1)
        assertTrue(LibraryCheck.sourceIsNoBetter(cd, 16, 44100))
        assertFalse(LibraryCheck.sourceIsNoBetter(cd, 24, 44100))
        assertFalse(LibraryCheck.sourceIsNoBetter(cd, 24, 96000))
        assertFalse(LibraryCheck.sourceIsNoBetter(cd, null, 44100))
        assertFalse(LibraryCheck.sourceIsNoBetter(cd, 16, 0))
    }

    private fun tones(topHz: Int, sr: Int = 44100): FloatArray {
        val rnd = java.util.Random(1)
        val freqs = (100 until topHz step 50).map { it.toDouble() to rnd.nextDouble() * 6.28 }
        return FloatArray(sr * 2) { i ->
            val t = i.toDouble() / sr
            (freqs.sumOf { (f, ph) -> kotlin.math.sin(2 * Math.PI * f * t + ph) } / freqs.size).toFloat()
        }
    }

    @Test
    fun `espectro cheio e lossless genuino`() {
        val r = LibraryCheck.spectralCheck(tones(21000), 44100)
        assertTrue(r.cutoffKhz >= 19.5)
        assertFalse(r.suspicious)
    }

    @Test
    fun `corte em 15 khz e suspeito de conversao`() {
        val r = LibraryCheck.spectralCheck(tones(15000), 44100)
        assertTrue(r.suspicious)
    }

    @Test
    fun `mix com hifen e com parenteses equivalem na deduplicacao`() {
        assertTrue(LibraryCheck.sameTrack("Work - Main Mix", "Work (Main Mix)"))
        assertTrue(LibraryCheck.sameTrack("Stay with Me - Original Club Mix", "Stay with Me (Original Club Mix)"))
        assertEquals(
            LibraryCheck.trackIdentity("Work - Extended Mix", "Artist"),
            LibraryCheck.trackIdentity("Work (Extended Mix)", "Artist"),
        )
        assertFalse(LibraryCheck.sameTrack("Work - Main Mix", "Work"))
    }

    @Test
    fun `lossy de alta qualidade aceita apenas mp3 e m4a com bitrate real minimo de 240 kbps`() {
        assertTrue(LibraryCheck.isLossyAudioOf("Smooth Sailing", "Smooth Sailing.mp3"))
        assertTrue(LibraryCheck.isLossyAudioOf("Smooth Sailing", "Smooth Sailing.m4a"))
        assertFalse(LibraryCheck.isLossyAudioOf("Smooth Sailing", "Smooth Sailing.ogg"))

        // 292s @ ~320 kbps = 11.68 MB -> aceito
        assertTrue(LibraryCheck.isHighQualityLossyBitrate(11_680_000L, 292))
        // 292s @ ~256 kbps = 9.34 MB -> aceito
        assertTrue(LibraryCheck.isHighQualityLossyBitrate(9_344_000L, 292))
        // 292s @ ~192 kbps = 7.00 MB -> rejeitado
        assertFalse(LibraryCheck.isHighQualityLossyBitrate(7_008_000L, 292))
        // 292s @ ~119 kbps (Ogg Opus) = 4.33 MB -> rejeitado
        assertFalse(LibraryCheck.isHighQualityLossyBitrate(4_331_873L, 292))
        // Abaixo de MIN_AUDIO_BYTES -> rejeitado mesmo sem duração
        assertFalse(LibraryCheck.isHighQualityLossyBitrate(100_000L, null))
        // Faixa curta (< 15s) acima de MIN_AUDIO_BYTES -> aceito
        assertTrue(LibraryCheck.isHighQualityLossyBitrate(350_000L, 10))
    }
}
