/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.album

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AlbumDateLabelTest {
    @Test
    fun `the raw timestamp is not shown`() {
        val label = albumDateLabel("2001-07-30T00:00:00Z", Locale.forLanguageTag("pt-BR"))
        assertTrue(label, label.contains("30") && label.contains("2001"))
        assertFalse(label, label.contains("T00"))
    }

    @Test
    fun `a date with only the year stays as it is`() {
        assertEquals("1973", albumDateLabel("1973"))
    }
}
