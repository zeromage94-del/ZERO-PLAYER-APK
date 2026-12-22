package re.muwmix.yuma.lyrics.language

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import re.muwmix.yuma.ai.AiLyricsDocument
import re.muwmix.yuma.ai.AiLyricsDocumentParser
import re.muwmix.yuma.ai.AiLyricsSegment
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class GoogleTranslateRateLimitException(message: String) : IOException(message)

object LyricsTranslator {
    private const val GOOGLE_PRIMARY_URL = "https://translate.googleapis.com/translate_a/single"
    private const val GOOGLE_FALLBACK_URL = "https://clients5.google.com/translate_a/single"

    private const val MAX_BATCH_ITEMS = 20
    private const val MAX_BATCH_CHARS = 1800
    private const val MAX_SPLIT_REQUESTS_PER_BATCH = 12
    private const val INTER_REQUEST_DELAY_MS = 120L
    private const val RATE_LIMIT_BACKOFF_MS = 700L
    private const val MAX_CACHE_FILES = 200
    private val SAFE_CACHE_KEY_REGEX = Regex("[^a-zA-Z0-9._-]")
    private val DOUBLE_BRACKET_MARKER_REGEX =
        Regex("""(?:\[\s*\[|［\s*［|【\s*【)\s*(\d+)\s*(?:\]\s*\]|］\s*］|】\s*】)""")
    private val SINGLE_BRACKET_MARKER_REGEX =
        Regex("""(?:^|\n)\s*(?:\[|［|【)\s*(\d+)\s*(?:\]|］|】)\s*""")

    internal val client: OkHttpClient by lazy {
        re.muwmix.yuma.innertube.network.SharedHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val LEGACY_LANGUAGE_MAP: Map<String, String> = mapOf(
        "AFRIKAANS" to "af",
        "ALBANIAN" to "sq",
        "AMHARIC" to "am",
        "ARABIC" to "ar",
        "ARMENIAN" to "hy",
        "ASSAMESE" to "as",
        "AZERBAIJANI" to "az",
        "BASQUE" to "eu",
        "BELARUSIAN" to "be",
        "BENGALI" to "bn",
        "BOSNIAN" to "bs",
        "BULGARIAN" to "bg",
        "BURMESE" to "my",
        "MYANMAR" to "my",
        "CATALAN" to "ca",
        "CEBUANO" to "ceb",
        "CHINESE" to "zh-CN",
        "CHINESE_SIMPLIFIED" to "zh-CN",
        "CHINESE_TRADITIONAL" to "zh-TW",
        "CORSICAN" to "co",
        "CROATIAN" to "hr",
        "CZECH" to "cs",
        "DANISH" to "da",
        "DUTCH" to "nl",
        "ENGLISH" to "en",
        "ESPERANTO" to "eo",
        "ESTONIAN" to "et",
        "FILIPINO" to "tl",
        "TAGALOG" to "tl",
        "FINNISH" to "fi",
        "FRENCH" to "fr",
        "FRISIAN" to "fy",
        "GALICIAN" to "gl",
        "GEORGIAN" to "ka",
        "GERMAN" to "de",
        "GREEK" to "el",
        "GUJARATI" to "gu",
        "HAITIAN_CREOLE" to "ht",
        "HAUSA" to "ha",
        "HAWAIIAN" to "haw",
        "HEBREW" to "he",
        "HINDI" to "hi",
        "HMONG" to "hmn",
        "HUNGARIAN" to "hu",
        "ICELANDIC" to "is",
        "IGBO" to "ig",
        "INDONESIAN" to "id",
        "IRISH" to "ga",
        "ITALIAN" to "it",
        "JAPANESE" to "ja",
        "JAVANESE" to "jv",
        "KANNADA" to "kn",
        "KAZAKH" to "kk",
        "KHMER" to "km",
        "KINYARWANDA" to "rw",
        "KOREAN" to "ko",
        "KURDISH" to "ku",
        "KURDISH_KURMANJI" to "ku",
        "KYRGYZ" to "ky",
        "LAO" to "lo",
        "LATIN" to "la",
        "LATVIAN" to "lv",
        "LITHUANIAN" to "lt",
        "LUXEMBOURGISH" to "lb",
        "MACEDONIAN" to "mk",
        "MALAGASY" to "mg",
        "MALAY" to "ms",
        "MALAYALAM" to "ml",
        "MALTESE" to "mt",
        "MAORI" to "mi",
        "MARATHI" to "mr",
        "MONGOLIAN" to "mn",
        "NEPALI" to "ne",
        "NORWEGIAN" to "no",
        "NYANJA" to "ny",
        "NYANJA_CHICHEWA" to "ny",
        "ODIA" to "or",
        "ODIA_ORIYA" to "or",
        "PASHTO" to "ps",
        "PERSIAN" to "fa",
        "POLISH" to "pl",
        "PORTUGUESE" to "pt",
        "PUNJABI" to "pa",
        "ROMANIAN" to "ro",
        "RUSSIAN" to "ru",
        "SAMOAN" to "sm",
        "SCOTS_GAELIC" to "gd",
        "SERBIAN" to "sr",
        "SESOTHO" to "st",
        "SHONA" to "sn",
        "SINDHI" to "sd",
        "SINHALA" to "si",
        "SLOVAK" to "sk",
        "SLOVENIAN" to "sl",
        "SOMALI" to "so",
        "SPANISH" to "es",
        "SUNDANESE" to "su",
        "SWAHILI" to "sw",
        "SWEDISH" to "sv",
        "TAJIK" to "tg",
        "TAMIL" to "ta",
        "TATAR" to "tt",
        "TELUGU" to "te",
        "THAI" to "th",
        "TURKISH" to "tr",
        "TURKMEN" to "tk",
        "UKRAINIAN" to "uk",
        "URDU" to "ur",
        "UIGHUR" to "ug",
        "UYGHUR" to "ug",
        "UZBEK" to "uz",
        "VIETNAMESE" to "vi",
        "WELSH" to "cy",
        "XHOSA" to "xh",
        "YIDDISH" to "yi",
        "YORUBA" to "yo",
        "ZULU" to "zu",
    )

    fun resolveTargetLanguageCode(targetLanguage: String): String {
        val trimmed = targetLanguage.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Unsupported language code: $targetLanguage")
        }

        val normalizedKey = trimmed.uppercase(Locale.ROOT).replace(' ', '_').replace('-', '_')
        LEGACY_LANGUAGE_MAP[normalizedKey]?.let { return it }

        val parts = trimmed.replace('_', '-').split('-').filter { it.isNotBlank() }
        if (parts.isEmpty() || parts.size > 2) {
            throw IllegalArgumentException("Unsupported language code: $targetLanguage")
        }

        val lang = parts[0].lowercase(Locale.ROOT)
        if (!lang.all { it in 'a'..'z' } || lang.length !in 2..3) {
            throw IllegalArgumentException("Unsupported language code: $targetLanguage")
        }

        return if (parts.size == 2) {
            val region = parts[1].uppercase(Locale.ROOT)
            "$lang-$region"
        } else {
            lang
        }
    }

    suspend fun translateText(
        text: String,
        targetLanguage: String,
    ): String = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext text
        val targetIso = resolveTargetLanguageCode(targetLanguage)
        translateViaGoogle(text, targetIso)
    }

    suspend fun translate(
        lyrics: String,
        targetLanguage: String,
        cacheDir: File? = null,
        cacheKey: String? = null,
    ): String {
        val document = AiLyricsDocumentParser.parse(lyrics)
        if (document.segments.isEmpty()) return lyrics
        return document.rebuild(
            translateLines(document, targetLanguage, cacheDir, cacheKey),
            resolveTargetLanguageCode(targetLanguage),
        )
    }

    /** Tradução de cada linha de [document], pelo ID da linha. */
    internal suspend fun translateLines(
        document: AiLyricsDocument,
        targetLanguage: String,
        cacheDir: File? = null,
        cacheKey: String? = null,
    ): Map<Int, String> = withContext(Dispatchers.IO) {
        val targetIso = resolveTargetLanguageCode(targetLanguage)
        val cacheFile = resolveCacheFile(cacheDir, cacheKey, targetIso)
        if (cacheFile != null) {
            readCachedTranslations(cacheFile, document.segments)?.let { cached ->
                return@withContext cached
            }
        }

        val translatedSegments = mutableMapOf<Int, String>()
        val missingSegments = document.segments.filter { !translatedSegments.containsKey(it.id) }
        if (missingSegments.isNotEmpty()) {
            val batches = missingSegments.chunkedForTranslator()
            batches.forEachIndexed { index, batch ->
                if (index > 0) delay(INTER_REQUEST_DELAY_MS)
                translateBatchWithTransport(
                    batch = batch,
                    targetIso = targetIso,
                    out = translatedSegments,
                    transport = { text, iso -> translateViaGoogle(text, iso) },
                )
            }
        }

        if (cacheFile != null && translatedSegments.size == document.segments.size) {
            writeCachedTranslations(cacheFile, document.segments, translatedSegments)
        }

        translatedSegments
    }

    internal suspend fun translateBatchWithTransport(
        batch: List<AiLyricsSegment>,
        targetIso: String,
        out: MutableMap<Int, String>,
        transport: suspend (String, String) -> String,
        interRequestDelayMs: Long = INTER_REQUEST_DELAY_MS,
    ) {
        val requestBudget = intArrayOf(MAX_SPLIT_REQUESTS_PER_BATCH)
        translateBatchRecursive(
            batch = batch,
            targetIso = targetIso,
            out = out,
            transport = transport,
            remainingBudget = requestBudget,
            interRequestDelayMs = interRequestDelayMs,
        )
    }

    private suspend fun translateBatchRecursive(
        batch: List<AiLyricsSegment>,
        targetIso: String,
        out: MutableMap<Int, String>,
        transport: suspend (String, String) -> String,
        remainingBudget: IntArray,
        interRequestDelayMs: Long,
    ) {
        if (batch.isEmpty()) return
        if (remainingBudget[0] <= 0) {
            throw IOException("Google Translate: limite de tentativas excedido para o lote")
        }
        remainingBudget[0]--

        if (batch.size == 1) {
            val segment = batch[0]
            out[segment.id] = transport(segment.text, targetIso).trim()
            return
        }

        val payload = encodeNumberedBatch(batch)
        val translatedJoined = transport(payload, targetIso)
        val parts = splitTranslatedBatch(translatedJoined, batch.size)

        if (parts != null) {
            batch.forEachIndexed { index, segment ->
                out[segment.id] = parts[index].trim()
            }
            return
        }

        // Binary split instead of line-by-line cascade to prevent HTTP 429 storms.
        val mid = batch.size / 2
        val left = batch.subList(0, mid)
        val right = batch.subList(mid, batch.size)
        if (interRequestDelayMs > 0L) delay(interRequestDelayMs)
        translateBatchRecursive(left, targetIso, out, transport, remainingBudget, interRequestDelayMs)
        if (interRequestDelayMs > 0L) delay(interRequestDelayMs)
        translateBatchRecursive(right, targetIso, out, transport, remainingBudget, interRequestDelayMs)
    }

    internal fun encodeNumberedBatch(batch: List<AiLyricsSegment>): String =
        batch.mapIndexed { index, segment -> "[[$index]] ${segment.text}" }.joinToString(separator = "\n")

    internal fun splitTranslatedBatch(
        translated: String,
        expectedSize: Int,
    ): List<String>? {
        if (expectedSize <= 0) return emptyList()
        extractByMarkerRegex(translated, DOUBLE_BRACKET_MARKER_REGEX, expectedSize)?.let { return it }
        extractByMarkerRegex(translated, SINGLE_BRACKET_MARKER_REGEX, expectedSize)?.let { return it }
        // Fallback por linhas quando o Google Translate altera/remove os marcadores [[n]],
        // preservando correspondência 1:1 sem disparar rajadas recursivas (HTTP 429).
        val lines = translated.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size == expectedSize) {
            return lines.map { line ->
                line.replace(LEADING_MARKER_STRIP_REGEX, "").trim()
            }
        }
        return null
    }

    private val LEADING_MARKER_STRIP_REGEX =
        Regex("""^(?:[\[\(［【]{1,2}\s*\d+\s*[\]\)］】]{1,2}\s*)""")

    private fun extractByMarkerRegex(
        translated: String,
        regex: Regex,
        expectedSize: Int,
    ): List<String>? {
        val matches = regex.findAll(translated).toList()
        if (matches.size != expectedSize) return null
        val extracted = ArrayList<String>(expectedSize)
        for (expectedIndex in 0 until expectedSize) {
            val match = matches[expectedIndex]
            val parsedIndex = match.groupValues[1].toIntOrNull() ?: return null
            if (parsedIndex != expectedIndex) return null
            val contentStart = match.range.last + 1
            val contentEnd = matches.getOrNull(expectedIndex + 1)?.range?.first ?: translated.length
            if (contentEnd < contentStart) return null
            extracted.add(translated.substring(contentStart, contentEnd).trim())
        }
        return extracted
    }

    private suspend fun translateViaGoogle(
        text: String,
        targetIso: String,
    ): String {
        val primaryResult = runCatching {
            executeGoogleTranslateRequest(
                baseUrl = GOOGLE_PRIMARY_URL,
                clientParam = "gtx",
                text = text,
                targetIso = targetIso,
            )
        }
        if (primaryResult.isSuccess) {
            return primaryResult.getOrThrow()
        }
        val primaryError = primaryResult.exceptionOrNull()
        if (primaryError is UnknownHostException || primaryError is SocketTimeoutException) {
            throw IOException("Sem conexão com a internet para traduzir a letra.", primaryError)
        }
        if (primaryError is GoogleTranslateRateLimitException) {
            delay(RATE_LIMIT_BACKOFF_MS)
        }

        return try {
            executeGoogleTranslateRequest(
                baseUrl = GOOGLE_FALLBACK_URL,
                clientParam = "dict-chrome-ex",
                text = text,
                targetIso = targetIso,
            )
        } catch (fallbackError: GoogleTranslateRateLimitException) {
            throw GoogleTranslateRateLimitException(
                "Google Translate limitou requisições (HTTP 429). Aguarde instantes ou use tradução por IA."
            )
        } catch (fallbackError: UnknownHostException) {
            throw IOException("Sem conexão com a internet para traduzir a letra.", fallbackError)
        }
    }

    private fun executeGoogleTranslateRequest(
        baseUrl: String,
        clientParam: String,
        text: String,
        targetIso: String,
    ): String {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("client", clientParam)
            .addQueryParameter("sl", "auto")
            .addQueryParameter("tl", targetIso)
            .addQueryParameter("dt", "t")
            .addQueryParameter("q", text)
            .build()

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 429) {
                throw GoogleTranslateRateLimitException("Google Translate HTTP 429")
            }
            if (!response.isSuccessful) {
                throw IOException("Google Translate HTTP ${response.code}")
            }
            val body = response.body.string()
            val root = JSONArray(body)
            val sentences = root.optJSONArray(0) ?: throw IOException("Malformed Google Translate response")
            val builder = StringBuilder()
            for (i in 0 until sentences.length()) {
                val part = sentences.optJSONArray(i)?.optString(0).orEmpty()
                builder.append(part)
            }
            return builder.toString()
        }
    }

    private fun resolveCacheFile(
        cacheDir: File?,
        cacheKey: String?,
        targetIso: String,
    ): File? {
        if (cacheDir == null || cacheKey.isNullOrBlank()) return null
        val safeKey = cacheKey.replace(SAFE_CACHE_KEY_REGEX, "_")
        val dir = File(cacheDir, "lyrics_translations")
        return File(dir, "${safeKey}_$targetIso.json")
    }

    private fun readCachedTranslations(
        cacheFile: File,
        segments: List<AiLyricsSegment>,
    ): Map<Int, String>? {
        if (!cacheFile.exists()) return null
        // Marca uso recente para a remoção LRU.
        runCatching { cacheFile.setLastModified(System.currentTimeMillis()) }
        return runCatching {
            val json = JSONObject(cacheFile.readText())
            val lines = json.optJSONArray("lines") ?: return null
            if (lines.length() != segments.size) return null
            val out = mutableMapOf<Int, String>()
            for (i in segments.indices) {
                val translated = lines.optString(i, "")
                if (translated.isBlank()) return null
                out[segments[i].id] = translated
            }
            out
        }.getOrElse {
            runCatching { cacheFile.delete() }
            null
        }
    }

    private fun writeCachedTranslations(
        cacheFile: File,
        segments: List<AiLyricsSegment>,
        translations: Map<Int, String>,
    ) {
        runCatching {
            val dir = cacheFile.parentFile ?: return
            dir.mkdirs()
            val lines = JSONArray()
            segments.forEach { segment ->
                lines.put(translations[segment.id] ?: segment.text)
            }
            val json = JSONObject().put("lines", lines)
            // Escrita atômica: temp único no mesmo diretório + rename (sem arquivo meio escrito).
            val temp = File.createTempFile("tr_", ".tmp", dir)
            try {
                temp.writeText(json.toString())
                if (!temp.renameTo(cacheFile)) {
                    cacheFile.delete()
                    if (!temp.renameTo(cacheFile)) throw IOException("Could not move translation cache file")
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
            evictOldCacheFiles(dir)
        }
    }

    /** Mantém no máximo [MAX_CACHE_FILES] traduções, removendo as usadas há mais tempo. */
    private fun evictOldCacheFiles(dir: File) {
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files
            .sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHE_FILES)
            .forEach { runCatching { it.delete() } }
    }

    private fun List<AiLyricsSegment>.chunkedForTranslator(): List<List<AiLyricsSegment>> {
        val chunks = ArrayList<List<AiLyricsSegment>>()
        val current = ArrayList<AiLyricsSegment>()
        var currentChars = 0

        forEach { segment ->
            val nextSize = currentChars + segment.text.length
            if (current.isNotEmpty() && (current.size >= MAX_BATCH_ITEMS || nextSize > MAX_BATCH_CHARS)) {
                chunks.add(current.toList())
                current.clear()
                currentChars = 0
            }
            current.add(segment)
            currentChars += segment.text.length
        }

        if (current.isNotEmpty()) chunks.add(current.toList())
        return chunks
    }

    fun formatLyricsSyncOffset(offsetMs: Int): String {
        val sign = if (offsetMs >= 0) "+" else "-"
        val absOffset = abs(offsetMs)
        val seconds = absOffset / 1000
        val millis = (absOffset % 1000) / 10
        return "%s%d.%02d s".format(sign, seconds, millis)
    }
}
