package re.muwmix.yuma.playback.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WidgetArtPruneTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun onlyTheMostRecentCoversStayAndOtherFilesAreNotTouched() {
        repeat(6) { index ->
            tmp.newFile("$WIDGET_ART_PREFIX$index.jpg").setLastModified(1_000_000L + index * 10_000L)
        }
        val other = tmp.newFile("lyrics.json").apply { setLastModified(1_000L) }

        pruneWidgetArt(tmp.root, keep = 2)

        assertTrue(other.exists())
        assertEquals(
            setOf("${WIDGET_ART_PREFIX}4.jpg", "${WIDGET_ART_PREFIX}5.jpg", "lyrics.json"),
            tmp.root.list()!!.toSet(),
        )
    }
}
