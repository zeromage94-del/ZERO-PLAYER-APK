/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifySectionOrderTest {
    private fun sections(vararg titles: String) = titles.map { SpotifyHomeSection(title = it, type = SectionType.PLAYLISTS) }

    @Test
    fun sectionsOnScreenStayWhereTheyWere() {
        val shown = sections("Mixes", "Recentes", "Rádios")
        val fresh = sections("Novidades", "Rádios", "Mixes", "Podcasts")

        assertEquals(
            listOf("Mixes", "Rádios", "Novidades", "Podcasts"),
            keepShownOrder(shown, fresh).map { it.title },
        )
    }

    @Test
    fun withNothingOnScreenTheOrderIsTheServersOne() {
        val fresh = sections("b", "a")

        assertEquals(fresh, keepShownOrder(emptyList(), fresh))
    }
}
