/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import org.json.JSONArray
import java.util.Locale

data class TranslatorLang(
    val name: String,
    val code: String,
)

object TranslatorLanguages {
    private val LOCALE_CODE_OVERRIDES = mapOf(
        "af" to "AFRIKAANS",
        "sq" to "ALBANIAN",
        "am" to "AMHARIC",
        "ar" to "ARABIC",
        "hy" to "ARMENIAN",
        "as" to "ASSAMESE",
        "az" to "AZERBAIJANI",
        "eu" to "BASQUE",
        "be" to "BELARUSIAN",
        "bn" to "BENGALI",
        "bs" to "BOSNIAN",
        "bg" to "BULGARIAN",
        "my" to "BURMESE",
        "ca" to "CATALAN",
        "ceb" to "CEBUANO",
        "co" to "CORSICAN",
        "hr" to "CROATIAN",
        "cs" to "CZECH",
        "da" to "DANISH",
        "nl" to "DUTCH",
        "en" to "ENGLISH",
        "eo" to "ESPERANTO",
        "et" to "ESTONIAN",
        "fil" to "FILIPINO",
        "tl" to "FILIPINO",
        "fi" to "FINNISH",
        "fr" to "FRENCH",
        "fy" to "FRISIAN",
        "gl" to "GALICIAN",
        "ka" to "GEORGIAN",
        "de" to "GERMAN",
        "el" to "GREEK",
        "gu" to "GUJARATI",
        "ht" to "HAITIAN_CREOLE",
        "ha" to "HAUSA",
        "haw" to "HAWAIIAN",
        "he" to "HEBREW",
        "iw" to "HEBREW",
        "hi" to "HINDI",
        "hmn" to "HMONG",
        "hu" to "HUNGARIAN",
        "is" to "ICELANDIC",
        "ig" to "IGBO",
        "id" to "INDONESIAN",
        "in" to "INDONESIAN",
        "ga" to "IRISH",
        "it" to "ITALIAN",
        "ja" to "JAPANESE",
        "jv" to "JAVANESE",
        "kn" to "KANNADA",
        "kk" to "KAZAKH",
        "km" to "KHMER",
        "rw" to "KINYARWANDA",
        "ko" to "KOREAN",
        "ku" to "KURDISH_KURMANJI",
        "ky" to "KYRGYZ",
        "lo" to "LAO",
        "la" to "LATIN",
        "lv" to "LATVIAN",
        "lt" to "LITHUANIAN",
        "lb" to "LUXEMBOURGISH",
        "mk" to "MACEDONIAN",
        "mg" to "MALAGASY",
        "ms" to "MALAY",
        "ml" to "MALAYALAM",
        "mt" to "MALTESE",
        "mi" to "MAORI",
        "mr" to "MARATHI",
        "mn" to "MONGOLIAN",
        "ne" to "NEPALI",
        "no" to "NORWEGIAN",
        "nb" to "NORWEGIAN",
        "nn" to "NORWEGIAN",
        "ny" to "NYANJA_CHICHEWA",
        "or" to "ODIA_ORIYA",
        "ps" to "PASHTO",
        "fa" to "PERSIAN",
        "pl" to "POLISH",
        "pt" to "PORTUGUESE",
        "pa" to "PUNJABI",
        "ro" to "ROMANIAN",
        "ru" to "RUSSIAN",
        "sm" to "SAMOAN",
        "gd" to "SCOTS_GAELIC",
        "sr" to "SERBIAN",
        "st" to "SESOTHO",
        "sn" to "SHONA",
        "sd" to "SINDHI",
        "si" to "SINHALA",
        "sk" to "SLOVAK",
        "sl" to "SLOVENIAN",
        "so" to "SOMALI",
        "es" to "SPANISH",
        "su" to "SUNDANESE",
        "sw" to "SWAHILI",
        "sv" to "SWEDISH",
        "tg" to "TAJIK",
        "ta" to "TAMIL",
        "tt" to "TATAR",
        "te" to "TELUGU",
        "th" to "THAI",
        "tr" to "TURKISH",
        "tk" to "TURKMEN",
        "uk" to "UKRAINIAN",
        "ur" to "URDU",
        "ug" to "UIGHUR",
        "uz" to "UZBEK",
        "vi" to "VIETNAMESE",
        "cy" to "WELSH",
        "xh" to "XHOSA",
        "yi" to "YIDDISH",
        "ji" to "YIDDISH",
        "yo" to "YORUBA",
        "zu" to "ZULU",
    )

    private val CODE_ALIASES = mapOf(
        "CHINESE" to "CHINESE_SIMPLIFIED",
        "ZH" to "CHINESE_SIMPLIFIED",
        "ZH_CN" to "CHINESE_SIMPLIFIED",
        "ZH_SG" to "CHINESE_SIMPLIFIED",
        "ZH_HANS" to "CHINESE_SIMPLIFIED",
        "ZH_TW" to "CHINESE_TRADITIONAL",
        "ZH_HK" to "CHINESE_TRADITIONAL",
        "ZH_MO" to "CHINESE_TRADITIONAL",
        "ZH_HANT" to "CHINESE_TRADITIONAL",
        "PT_BR" to "PORTUGUESE",
        "PT_PT" to "PORTUGUESE",
        "KURDISH" to "KURDISH_KURMANJI",
        "NYANJA" to "NYANJA_CHICHEWA",
        "ODIA" to "ODIA_ORIYA",
        "UYGHUR" to "UIGHUR",
        "MYANMAR" to "BURMESE",
        "TAGALOG" to "FILIPINO",
    )

    /**
     * Load languages from assets/translator_languages.json.
     * Expected format: [{"name":"Japanese","code":"JAPANESE"}, ...]
     * Falls back to a small built-in list on error or missing asset.
     */
    fun load(context: Context): List<TranslatorLang> {
        try {
            val json =
                context.assets
                    .open("translator_languages.json")
                    .bufferedReader()
                    .use { it.readText() }
            val arr = JSONArray(json)
            val out = mutableListOf<TranslatorLang>()
            for (i in 0 until arr.length()) {
                val o = arr.opt(i)
                if (o is String) {
                    val name = o
                    val code = name.uppercase(Locale.ROOT).replace(' ', '_')
                    out.add(TranslatorLang(name, code))
                } else {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", obj.optString("label", ""))
                    val code = obj.optString("code", name.uppercase(Locale.ROOT).replace(' ', '_'))
                    if (name.isNotBlank()) out.add(TranslatorLang(name, code))
                }
            }
            if (out.isNotEmpty()) return out
        } catch (_: Exception) {
            // ignore and fallback
        }

        // Fallback list
        return listOf(
            TranslatorLang("English", "ENGLISH"),
            TranslatorLang("Portuguese", "PORTUGUESE"),
            TranslatorLang("Japanese", "JAPANESE"),
            TranslatorLang("Spanish", "SPANISH"),
            TranslatorLang("Chinese (Simplified)", "CHINESE_SIMPLIFIED"),
            TranslatorLang("Chinese (Traditional)", "CHINESE_TRADITIONAL"),
            TranslatorLang("Korean", "KOREAN"),
            TranslatorLang("French", "FRENCH"),
            TranslatorLang("German", "GERMAN"),
        )
    }

    /**
     * Maps a device [Locale] to a valid code present in [languages], handling compound locales
     * such as `zh-CN`/`zh-SG` -> `CHINESE_SIMPLIFIED`, `zh-TW`/`zh-HK` -> `CHINESE_TRADITIONAL`,
     * `pt-BR`/`pt-PT` -> `PORTUGUESE`, etc.
     */
    fun resolveDefaultLanguageCode(
        locale: Locale,
        languages: List<TranslatorLang>,
    ): String {
        if (languages.isEmpty()) return ""
        val availableCodes = languages.map { it.code }.toSet()

        val language = locale.language.lowercase(Locale.ROOT)
        val country = locale.country.uppercase(Locale.ROOT)
        val script = locale.script.lowercase(Locale.ROOT)

        val candidates = buildList {
            if (language == "zh") {
                val isTraditional = script == "hant" || country in setOf("TW", "HK", "MO")
                add(if (isTraditional) "CHINESE_TRADITIONAL" else "CHINESE_SIMPLIFIED")
                add("CHINESE_SIMPLIFIED")
            }
            LOCALE_CODE_OVERRIDES[language]?.let { add(it) }
            val displayCode = locale.getDisplayLanguage(Locale.ENGLISH)
                .uppercase(Locale.ROOT)
                .replace(' ', '_')
            if (displayCode.isNotBlank()) {
                CODE_ALIASES[displayCode]?.let { add(it) }
                add(displayCode)
            }
        }

        candidates.firstOrNull { it in availableCodes }?.let { return it }
        candidates.forEach { candidate ->
            languages.firstOrNull { it.code.startsWith("${candidate}_") }?.let { return it.code }
        }
        return "ENGLISH".takeIf { it in availableCodes } ?: languages.first().code
    }

    /**
     * Ensures [currentCode] matches an entry in [languages]; otherwise normalizes aliases
     * or falls back to [resolveDefaultLanguageCode].
     */
    fun resolveValidLanguageCode(
        currentCode: String,
        locale: Locale,
        languages: List<TranslatorLang>,
    ): String {
        if (languages.isEmpty()) return ""
        val availableCodes = languages.map { it.code }.toSet()
        val trimmed = currentCode.trim()
        if (trimmed in availableCodes) return trimmed

        if (trimmed.isNotBlank()) {
            val normalized = trimmed.uppercase(Locale.ROOT).replace('-', '_').replace(' ', '_')
            if (normalized in availableCodes) return normalized
            CODE_ALIASES[normalized]?.takeIf { it in availableCodes }?.let { return it }
            LOCALE_CODE_OVERRIDES[normalized.lowercase(Locale.ROOT)]?.takeIf { it in availableCodes }?.let { return it }
            val baseLang = normalized.substringBefore('_').lowercase(Locale.ROOT)
            LOCALE_CODE_OVERRIDES[baseLang]?.takeIf { it in availableCodes }?.let { return it }
        }

        return resolveDefaultLanguageCode(locale, languages)
    }
}
