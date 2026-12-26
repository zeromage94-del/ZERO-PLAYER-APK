package re.muwmix.yuma.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ShaderCacheGuardTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** O mesmo formato de `FileBlobCache` e `BlobCache::flatten` do Android em 64 bits. */
    private fun cache(vararg valueSizes: Int, buildId: String = "CP1A.260505.005"): File {
        fun align4(size: Int) = (size + 3) and 3.inv()
        val header = align4(32 + buildId.length)
        val buffer = ByteBuffer.allocate(8 + header + valueSizes.sumOf { align4(16 + 4 + it) }).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("EGL$".toByteArray()).putInt(0)
        buffer.putInt(0x5F426224).putInt(3).putInt(0).putInt(0).putLong(valueSizes.size.toLong())
        buffer.putInt(buildId.length).put(buildId.toByteArray())
        var position = 8 + header
        for (size in valueSizes) {
            buffer.position(position)
            buffer.putLong(4).putLong(size.toLong())
            position += align4(16 + 4 + size)
        }
        return temp.newFile().apply { writeBytes(buffer.array()) }
    }

    @Test
    fun `a pipeline entry near the system limit is full, wherever it is`() {
        val nearLimit = 2 * 1024 * 1024 - 20_001
        assertTrue(ShaderCacheGuard.isFull(cache(nearLimit)))
        assertTrue(ShaderCacheGuard.isFull(cache(8_191, 12_002, nearLimit, 77)))
    }

    @Test
    fun `many small shaders are not a full cache`() {
        assertFalse(ShaderCacheGuard.isFull(cache(1_000_000, 900_001, 800_002, 300_003)))
        assertFalse(ShaderCacheGuard.isFull(cache(5_000)))
    }

    @Test
    fun `an unknown format is left alone`() {
        assertFalse(ShaderCacheGuard.isFull(File(temp.root, "missing")))
        assertFalse(ShaderCacheGuard.isFull(temp.newFile().apply { writeBytes(ByteArray(3_000_000)) }))
        assertFalse(ShaderCacheGuard.isFull(temp.newFile().apply { writeBytes("EGL$".toByteArray() + ByteArray(3_000_000) { 7 }) }))
    }
}
