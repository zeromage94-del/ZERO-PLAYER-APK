package re.muwmix.yuma.ui.player.player_0

import org.junit.Assert.assertEquals
import org.junit.Test

class UprightControlsHeightTest {
    @Test
    fun theCoverAlwaysKeepsItsMinimum() {
        assertEquals(800 - 56 - 120, uprightControlsMaxHeight(maxHeight = 800, toolbarHeight = 56, minCover = 120))
    }

    @Test
    fun aShortWindowGivesTheCoverAQuarterAndTheRestToTheControls() {
        assertEquals(300 - 56 - 75, uprightControlsMaxHeight(maxHeight = 300, toolbarHeight = 56, minCover = 120))
        assertEquals(0, uprightControlsMaxHeight(maxHeight = 40, toolbarHeight = 56, minCover = 120))
    }
}
