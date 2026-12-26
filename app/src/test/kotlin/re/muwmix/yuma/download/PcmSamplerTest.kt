package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmSamplerTest {
    @Test
    fun `decodes 16-bit signed PCM stereo to mono float`() {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            // Frame 0: L = +16384 (+0.5), R = 0 -> avg +0.25
            putShort(16_384)
            putShort(0)
            // Frame 1: L = -32768 (-1.0), R = -32768 (-1.0) -> avg -1.0
            putShort(Short.MIN_VALUE)
            putShort(Short.MIN_VALUE)
            flip()
        }
        val out = FloatArray(4)
        val written = PcmSampler.decodePcmChunk(buf, PcmSampler.PCM_16BIT, channels = 2, out = out, offset = 0, target = 4)

        assertEquals(2, written)
        assertEquals(0.25f, out[0], 1e-4f)
        assertEquals(-1.0f, out[1], 1e-4f)
    }

    @Test
    fun `decodes 24-bit packed signed little-endian PCM accurately`() {
        // 3 mono samples: +8388607 (0x7FFFFF -> ~+1.0), -8388608 (0x800000 -> -1.0), -4194304 (0xC00000 -> -0.5)
        val raw = byteArrayOf(
            0xFF.toByte(), 0xFF.toByte(), 0x7F.toByte(),
            0x00.toByte(), 0x00.toByte(), 0x80.toByte(),
            0x00.toByte(), 0x00.toByte(), 0xC0.toByte(),
        )
        val out = FloatArray(4)
        val written = PcmSampler.decodePcmChunk(ByteBuffer.wrap(raw), PcmSampler.PCM_24BIT_PACKED, channels = 1, out = out, offset = 0, target = 4)

        assertEquals(3, written)
        assertEquals(8_388_607f / 8_388_608f, out[0], 1e-6f)
        assertEquals(-1.0f, out[1], 1e-6f)
        assertEquals(-0.5f, out[2], 1e-6f)
    }

    @Test
    fun `decodes 24-bit packed stereo downmixed to mono`() {
        // Frame 0: L = +4194304 (+0.5 -> 0x400000), R = -4194304 (-0.5 -> 0xC00000) -> avg 0.0
        // Frame 1: L = +4194304 (+0.5), R = +4194304 (+0.5) -> avg +0.5
        val raw = byteArrayOf(
            0x00, 0x00, 0x40,
            0x00, 0x00, 0xC0.toByte(),
            0x00, 0x00, 0x40,
            0x00, 0x00, 0x40,
        )
        val out = FloatArray(4)
        val written = PcmSampler.decodePcmChunk(ByteBuffer.wrap(raw), PcmSampler.PCM_24BIT_PACKED, channels = 2, out = out, offset = 0, target = 4)

        assertEquals(2, written)
        assertEquals(0.0f, out[0], 1e-6f)
        assertEquals(0.5f, out[1], 1e-6f)
    }

    @Test
    fun `decodes 32-bit signed little-endian PCM accurately`() {
        val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(Int.MAX_VALUE)
            putInt(Int.MIN_VALUE)
            putInt(1_073_741_824) // +0.5
            putInt(-1_073_741_824) // -0.5
            flip()
        }
        val out = FloatArray(4)
        val written = PcmSampler.decodePcmChunk(buf, PcmSampler.PCM_32BIT, channels = 1, out = out, offset = 0, target = 4)

        assertEquals(4, written)
        assertEquals(1.0f, out[0], 1e-6f)
        assertEquals(-1.0f, out[1], 1e-6f)
        assertEquals(0.5f, out[2], 1e-6f)
        assertEquals(-0.5f, out[3], 1e-6f)
    }

    @Test
    fun `decodes float PCM stereo to mono`() {
        val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.6f)
            putFloat(0.2f)
            putFloat(-0.8f)
            putFloat(-0.4f)
            flip()
        }
        val out = FloatArray(4)
        val written = PcmSampler.decodePcmChunk(buf, PcmSampler.PCM_FLOAT, channels = 2, out = out, offset = 0, target = 4)

        assertEquals(2, written)
        assertEquals(0.4f, out[0], 1e-6f)
        assertEquals(-0.6f, out[1], 1e-6f)
    }

    @Test
    fun `rejects unknown PCM encoding safely`() {
        val buf = ByteBuffer.wrap(ByteArray(16))
        val out = FloatArray(4)
        val written = PcmSampler.decodePcmChunk(buf, encoding = 9999, channels = 2, out = out, offset = 0, target = 4)

        assertEquals(-1, written)
    }

    @Test
    fun `rejects invalid sample rates, channel counts, and durations without overflow or OOM`() {
        assertNull(PcmSampler.computeTargetSamples(sampleRate = 0, channels = 2, seconds = 12))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = -48_000, channels = 2, seconds = 12))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = 4_000, channels = 2, seconds = 12))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = 1_000_000, channels = 2, seconds = 12))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = Int.MAX_VALUE, channels = 2, seconds = 60))

        assertNull(PcmSampler.computeTargetSamples(sampleRate = 48_000, channels = 0, seconds = 12))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = 48_000, channels = 9, seconds = 12))

        assertNull(PcmSampler.computeTargetSamples(sampleRate = 48_000, channels = 2, seconds = 0))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = 48_000, channels = 2, seconds = -1))
        assertNull(PcmSampler.computeTargetSamples(sampleRate = 48_000, channels = 2, seconds = 61))

        val standard = PcmSampler.computeTargetSamples(sampleRate = 44_100, channels = 2, seconds = 12)
        assertEquals(44_100 * 12, standard)

        // 384 kHz * 60s = 23,040,000 samples would risk OOM; must be safely capped
        val capped = PcmSampler.computeTargetSamples(sampleRate = 384_000, channels = 2, seconds = 60)
        assertNotNull(capped)
        assertTrue(capped!! <= PcmSampler.MAX_TARGET_SAMPLES)
        assertEquals(PcmSampler.MAX_TARGET_SAMPLES, capped)
    }
}
