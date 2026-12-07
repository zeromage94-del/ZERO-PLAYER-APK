package moe.rukamori.archivetune.download

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryIntegrityCheckerTest {

    @Test
    fun detectsZeroByteCorruptAndOrphanPartFilesWithoutTouchingValidFlac() {
        val root = Files.createTempDirectory("integrity_check_test").toFile()
        try {
            val validFlac = File(root, "valid.flac").apply {
                writeBytes(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()) + ByteArray(64))
            }
            val zeroFlac = File(root, "empty.flac").apply { writeBytes(ByteArray(0)) }
            val corruptFlac = File(root, "corrupt.flac").apply { writeBytes("NOTFLAC12345".toByteArray()) }
            val orphanPart = File(root, "unfinished.flac.part").apply { writeBytes("partial".toByteArray()) }

            val report = LocalLibraryIntegrityChecker.inspectDirectory(root)
            assertEquals(3, report.scannedAudioCount)
            assertEquals(listOf(zeroFlac), report.zeroByteFiles)
            assertEquals(listOf(corruptFlac), report.corruptHeaderFiles)
            assertEquals(listOf(orphanPart), report.orphanPartFiles)
            assertEquals(3, report.totalIssues)

            val removed = LocalLibraryIntegrityChecker.cleanupOrphanPartFiles(report.orphanPartFiles)
            assertEquals(1, removed)
            assertFalse(orphanPart.exists())
            assertTrue(validFlac.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
