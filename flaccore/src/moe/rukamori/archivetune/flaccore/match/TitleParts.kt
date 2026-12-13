/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.flaccore.match

import java.text.Normalizer

/**
 * Números de parte de um título: "(Pts. I-V)", "Pt. 2", "(Parte 1)", "Vol. III".
 * Partes diferentes são músicas diferentes, mesmo quando o resto do título é igual.
 */
object TitleParts {
    private const val NUMBER = """(?:\d{1,3}|[ivx]{1,6})"""
    private val PART =
        Regex(
            """\b(parts?|pts?|partes?|vol|vols|volume|volumes|act|ato|chapter|capitulo)(\.?\s*)""" +
                """($NUMBER(?:\s*(?:,|-|–|—|&|\+|/|_|\band\b|\bto\b|\be\b|\ba\b|\by\b)\s*$NUMBER)*)(?![\p{L}\p{N}])""",
            RegexOption.IGNORE_CASE,
        )
    private val NUMBERS = Regex("""(?<![\p{L}\p{N}])$NUMBER(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("""\p{Mn}+""")
    private val BRACKETS = Regex("""\s*[(\[][^)\]]*[)\]]""")

    /** "(Pts. I-V)" e "Parts 1-5" → [1, 5]; sem número de parte → lista vazia. */
    fun of(title: String): List<Int> =
        PART.findAll(fold(title)).flatMap { part -> NUMBERS.findAll(part.groupValues[3]).map { value(it.value) } }.toList()

    /** Troca os algarismos romanos das partes por números: "(Pts. I-V)" → "(Pts. 1-5)". */
    fun withArabicNumbers(title: String): String =
        PART.replace(title) { part ->
            part.groupValues[1] + part.groupValues[2] +
                NUMBERS.replace(part.groupValues[3]) { value(it.value).toString() }
        }

    /** Título sem o que está entre parênteses ou colchetes. */
    fun withoutBrackets(title: String): String = BRACKETS.replace(title, "").trim()

    private fun fold(text: String): String = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")

    private fun value(number: String): Int {
        number.toIntOrNull()?.let { return it }
        val digits = number.lowercase().map { if (it == 'x') 10 else if (it == 'v') 5 else 1 }
        return digits.foldIndexed(0) { i, total, digit -> if (digit < (digits.getOrNull(i + 1) ?: 0)) total - digit else total + digit }
    }
}
