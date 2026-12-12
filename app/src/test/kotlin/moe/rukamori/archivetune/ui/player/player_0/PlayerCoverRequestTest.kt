package moe.rukamori.archivetune.ui.player.player_0

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoverRequestTest {
    @Test
    fun theCoverFillsTheWidestOneWithoutBeingDecodedWhole() {
        assertEquals(960, playerCoverSizePx(720, 1_600))
        assertEquals(1_440, playerCoverSizePx(1_080, 2_400))
        assertEquals(1_440, playerCoverSizePx(1_440, 3_200))
        assertEquals(1_440, playerCoverSizePx(3_840, 2_160))
        assertEquals(playerCoverSizePx(1_080, 2_400), playerCoverSizePx(2_400, 1_080))
        assertTrue(playerCoverSizePx(0, 0) > 0)
    }
}
