/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDateTime

class AutoBackupTest {
    @Test
    fun `keeps the four latest automatic copies`() {
        val copies = (1..6).map { AutoBackup.copyName(LocalDateTime.of(2027, 1, it, 3, 0)) }

        assertEquals(listOf(copies[1], copies[0]), AutoBackup.outdated(copies.shuffled()))
    }

    @Test
    fun `never deletes a manual backup or another file of the folder`() {
        val others =
            listOf(
                "ZeroPlayer_Completo_20200101_0000.backup",
                "Zero Player_20200101000000.backup",
                "ZeroPlayer_Auto_notas.txt",
                "musica.flac",
            )
        val copies = (1..4).map { AutoBackup.copyName(LocalDateTime.of(2027, 1, it, 3, 0)) }

        assertEquals(emptyList<String>(), AutoBackup.outdated(others + copies))
    }

    @Test
    fun `recognizes its copies when the folder app adds an extension`() {
        val copies = (1..5).map { AutoBackup.copyName(LocalDateTime.of(2027, 1, it, 3, 0)) + ".bin" }

        assertEquals(listOf(copies[0]), AutoBackup.outdated(copies))
    }

    @Test
    fun `the folder of this device never goes into a backup nor comes from one`() {
        AutoBackup.PREFERENCE_NAMES.forEach { name ->
            assertFalse(belongsToBackup(name, BackupCategory.entries.toSet()))
        }
    }

    @Test
    fun `accounts stay out of the automatic copy`() {
        assertFalse(BackupCategory.ACCOUNT in AutoBackup.CATEGORIES)
    }
}
