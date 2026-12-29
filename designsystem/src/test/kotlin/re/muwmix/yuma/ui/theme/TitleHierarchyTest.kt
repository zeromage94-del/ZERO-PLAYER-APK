package re.muwmix.yuma.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A section title and the song name right below it once shared colour and weight, and were hard to tell apart. */
class TitleHierarchyTest {
    private val typographies =
        mapOf("app" to AppTypography, "Overclock" to OverclockTypography, "system" to typographyFor(FontFamily.Default))

    @Test
    fun `titles are larger and bolder than the names below them`() {
        typographies.forEach { (name, typography) ->
            val song = typography.bodyLarge.boldIf(false)
            val titles = listOf(typography.sectionTitle, typography.groupTitle)

            titles.forEach { title ->
                assertTrue("$name: title size", title.fontSize.value > song.fontSize.value)
                assertEquals("$name: title weight", FontWeight.Bold, title.fontWeight)
            }
            assertEquals("$name: song weight", FontWeight.Normal, song.fontWeight)
        }
    }

    @Test
    fun `sizes step down from the screen title to the details of a song`() {
        typographies.forEach { (name, typography) ->
            val sizes =
                with(typography) { listOf(headlineMedium, sectionTitle, groupTitle, bodyLarge, bodySmall) }.map { it.fontSize.value }

            assertEquals(name, sizes.distinct().sortedDescending(), sizes)
        }
    }

    @Test
    fun `only the name that is playing is bold, at the same size`() {
        val song = AppTypography.bodyLarge

        assertEquals(song.copy(fontWeight = FontWeight.Bold), song.boldIf(true))
        assertEquals(song, song.boldIf(false))
    }

    @Test
    fun `section titles keep the Overclock typeface`() {
        assertEquals(OverclockTitleFontFamily, OverclockTypography.sectionTitle.fontFamily)
        assertEquals(OverclockTitleFontFamily, OverclockTypography.groupTitle.fontFamily)
        assertEquals(AppFontFamily, OverclockTypography.bodyLarge.fontFamily)
    }
}
