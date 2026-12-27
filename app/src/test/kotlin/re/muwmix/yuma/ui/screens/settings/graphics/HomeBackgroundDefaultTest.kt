/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings.graphics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.constants.HomeBackgroundStyle

class HomeBackgroundDefaultTest {
    @Test
    fun missingOrPresetBackground_isAutomatic() {
        assertTrue(isAutomaticHomeBackground(null, GraphicsPreset.HIGH))
        GraphicsPreset.entries.forEach { preset ->
            assertTrue(isAutomaticHomeBackground(preset.formerHomeBackgroundStyle.name, preset))
        }
    }

    @Test
    fun backgroundPickedInGraphics_isKept() {
        assertFalse(isAutomaticHomeBackground(HomeBackgroundStyle.MESH.name, GraphicsPreset.HIGH))
        assertFalse(isAutomaticHomeBackground(HomeBackgroundStyle.OFF.name, GraphicsPreset.LOW))
    }
}
