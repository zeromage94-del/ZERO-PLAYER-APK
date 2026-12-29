package re.muwmix.yuma.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.nio.ByteBuffer
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The app font has every character of the translations below. The languages left out (Arabic, Urdu,
 * Japanese, Korean and Chinese) use the system font, as they always did.
 */
class AppFontCoverageTest {
    private val translations =
        listOf(
            "", "-de-rDE", "-es", "-et", "-fr", "-hi", "-in-rID", "-it", "-iw", "-jv", "-ml", "-ms", "-nl",
            "-pl", "-pt-rBR", "-ro", "-ru", "-sk", "-ta", "-th", "-tr", "-uk", "-vi",
        )

    /** The Overclock title font has no Cyrillic, Hebrew or Indic letters: those titles use the system font. */
    private val titleFontTranslations = translations - setOf("-hi", "-iw", "-ml", "-ru", "-ta", "-uk")

    @Test
    fun `both weights have every character of the translations`() {
        assertEquals(emptyList<String>(), missingCharacters(listOf("google_sans_regular", "google_sans_bold"), translations))
    }

    @Test
    fun `the Overclock title font has every letter of the translations it covers`() {
        val missing =
            missingCharacters(listOf("chakra_petch_bold"), titleFontTranslations) {
                // Some of these files also hold a few words in Cyrillic, which the system font draws.
                Character.isLetterOrDigit(it) && Character.UnicodeScript.of(it) != Character.UnicodeScript.CYRILLIC
            }

        assertEquals(emptyList<String>(), missing)
    }

    private fun missingCharacters(
        fontNames: List<String>,
        languages: List<String>,
        isRequired: (Int) -> Boolean = { true },
    ): List<String> {
        val fonts = fontNames.associateWith { characterMap(File("src/main/res/font/$it.ttf")) }

        return languages.flatMap { language ->
            val used = charactersOf(File("../app/src/main/res/values$language")).filterTo(HashSet(), isRequired)
            fonts.mapNotNull { (font, covered) -> (used - covered).takeIf { it.isNotEmpty() }?.let { "$font values$language: ${it.map(::name)}" } }
        }
    }

    private fun name(codePoint: Int) = "U+%04X".format(codePoint)

    private fun charactersOf(folder: File): Set<Int> {
        val files = folder.listFiles { file -> file.extension == "xml" }.orEmpty()
        check(files.isNotEmpty()) { "no translation in $folder" }
        return files
            .flatMap { file ->
                val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
                listOf("string", "item").flatMap { tag ->
                    val nodes = root.getElementsByTagName(tag)
                    (0 until nodes.length).flatMap { (nodes.item(it) as Element).textContent.codePoints().toArray().toList() }
                }
            }.filterTo(HashSet()) { it > ' '.code }
    }

    /** Characters of the font's `cmap` table (format 4 or 12). */
    private fun characterMap(file: File): Set<Int> {
        val font = ByteBuffer.wrap(file.readBytes())

        fun u16(at: Int) = font.getShort(at).toInt() and 0xFFFF
        val table =
            (0 until u16(4)).map { 12 + 16 * it }.first { font.getInt(it) == 0x636D6170 }.let { font.getInt(it + 8) }
        val covered = HashSet<Int>()
        for (index in 0 until u16(table + 2)) {
            val sub = table + font.getInt(table + 8 + 8 * index)
            when (u16(sub)) {
                4 -> {
                    val segments = u16(sub + 6) / 2
                    val ends = sub + 14
                    val starts = ends + 2 * segments + 2
                    for (i in 0 until segments) (u16(starts + 2 * i)..u16(ends + 2 * i)).forEach(covered::add)
                }

                12 -> {
                    for (i in 0 until font.getInt(sub + 12)) {
                        val group = sub + 16 + 12 * i
                        (font.getInt(group)..font.getInt(group + 4)).forEach(covered::add)
                    }
                }
            }
        }
        return covered
    }
}
