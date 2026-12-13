package moe.rukamori.archivetune.ui.system

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.assertEquals
import org.junit.Test

class BarScrollVisibilityTest {
    @Test
    fun `changing screens brings the bar back after it was scrolled away`() {
        val bar = BarScrollVisibilityState(hideDistancePx = 100f)
        bar.nestedScrollConnection.onPreScroll(Offset(0f, -150f), NestedScrollSource.UserInput)
        assertEquals(0f, bar.scrollVisibilityFactor)

        bar.show()
        assertEquals(1f, bar.scrollVisibilityFactor)

        // A distância já rolada também zera: um toque leve na tela nova não some com a barra.
        bar.nestedScrollConnection.onPreScroll(Offset(0f, -10f), NestedScrollSource.UserInput)
        assertEquals(1f, bar.scrollVisibilityFactor)
    }
}
