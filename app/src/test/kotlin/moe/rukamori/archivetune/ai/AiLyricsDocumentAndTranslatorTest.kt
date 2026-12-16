package moe.rukamori.archivetune.ai

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.lyrics.language.GoogleTranslateRateLimitException
import moe.rukamori.archivetune.lyrics.language.LyricsTranslator
import moe.rukamori.archivetune.lyrics.parsing.LrcParser
import moe.rukamori.archivetune.lyrics.parsing.ttml.TTMLParser
import moe.rukamori.archivetune.utils.TranslatorLang
import moe.rukamori.archivetune.utils.TranslatorLanguages
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale

class AiLyricsDocumentAndTranslatorTest {

    @Test
    fun `parseTtml declares missing namespaces and ignores supplementary spans`() {
        val rawTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" itunes:timing="Word">
                <head>
                    <metadata>
                        <itunes:songPart>Verse</itunes:songPart>
                    </metadata>
                </head>
                <body>
                    <div begin="00:01.000" end="00:10.000">
                        <p begin="00:01.000" end="00:05.000" itunes:key="L1">
                            <span begin="00:01.000" end="00:02.500">Hello </span>
                            <span begin="00:02.500" end="00:05.000">world</span>
                            <span ttm:role="x-roman">haro warudo</span>
                            <span ttm:role="x-bg">(yeah)</span>
                            <span ttm:role="x-translation" xml:lang="en">Old inline translation</span>
                        </p>
                    </div>
                </body>
            </tt>
        """.trimIndent()

        val doc = AiLyricsDocumentParser.parse(rawTtml)
        assertEquals("TTML", doc.formatName)
        assertEquals(1, doc.segments.size)
        assertEquals("Hello world", doc.segments[0].text)

        val rebuilt = doc.rebuild(mapOf(0 to "Olá mundo"), targetLanguage = "PORTUGUESE")
        assertTrue(rebuilt.contains("data-archivetune=\"translation\""))
        assertTrue(rebuilt.contains("xml:lang=\"pt\""))

        val parsedLines = TTMLParser.parseTTML(rebuilt)
        assertEquals(1, parsedLines.size)
        assertEquals("Hello world", parsedLines[0].text)
        assertEquals("Olá mundo", parsedLines[0].providerTranslationText)
        assertEquals("Olá mundo", parsedLines[0].providerTranslations["pt"])
    }

    @Test
    fun `rebuild TTML replaces pre-existing head translation so user translation always wins`() {
        val rawTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
                <head>
                    <metadata>
                        <translation xml:lang="pt">
                            <text for="L1">Tradução antiga do provedor</text>
                        </translation>
                    </metadata>
                </head>
                <body>
                    <div>
                        <p begin="00:01.000" end="00:04.000" itunes:key="L1">Good morning</p>
                    </div>
                </body>
            </tt>
        """.trimIndent()

        val doc = AiLyricsDocumentParser.parse(rawTtml)
        assertEquals("TTML", doc.formatName)
        val rebuilt = doc.rebuild(mapOf(0 to "Buenos días"), targetLanguage = "SPANISH")

        val parsed = TTMLParser.parseTTML(rebuilt)
        assertEquals(1, parsed.size)
        assertEquals("Buenos días", parsed[0].providerTranslationText)
        assertEquals("Buenos días", parsed[0].providerTranslations["es"])
        assertFalse(parsed[0].providerTranslations.containsKey("pt"))
    }

    @Test
    fun `enhanced LRC and YRC strip inline word timing tags for translation while preserving originals`() {
        val enhancedLrc = """
            [ti:Sample Track]
            [00:10.00] <00:10.00>Hello <00:10.50>world
            [12000,3000](12000,500,0)Good (12500,500,0)night
        """.trimIndent()

        val doc = AiLyricsDocumentParser.parse(enhancedLrc)
        assertEquals(2, doc.segments.size)
        assertEquals("Hello world", doc.segments[0].text)
        assertEquals("Good night", doc.segments[1].text)

        val rebuilt = doc.rebuild(mapOf(0 to "Olá mundo", 1 to "Boa noite"), targetLanguage = "pt")
        assertTrue(rebuilt.contains("[ti:Sample Track]"))
        assertTrue(rebuilt.contains("[00:10.00] <00:10.00>Hello <00:10.50>world\n[00:10.00] Olá mundo"))
        assertTrue(rebuilt.contains("[12000,3000](12000,500,0)Good (12500,500,0)night\n[12000,3000]Boa noite"))

        val parsed = LrcParser.parseLyrics(rebuilt)
        assertEquals(2, parsed.size)
        assertEquals("Hello world", parsed[0].text)
        assertEquals("Olá mundo", parsed[0].providerTranslationText)
        assertEquals("Good night", parsed[1].text)
        assertEquals("Boa noite", parsed[1].providerTranslationText)
    }

    @Test
    fun `plain text re-translation replaces previous translation without duplicating lines`() {
        val plain = "First line\nSecond line"
        val firstDoc = AiLyricsDocumentParser.parse(plain)
        assertEquals(2, firstDoc.segments.size)

        val translatedOnce = firstDoc.rebuild(mapOf(0 to "Primeira linha", 1 to "Segunda linha"))
        val parsedOnce = LrcParser.parsePlainLyrics(translatedOnce)
        assertEquals(2, parsedOnce.size)
        assertEquals("First line", parsedOnce[0].text)
        assertEquals("Primeira linha", parsedOnce[0].providerTranslationText)
        assertEquals("Second line", parsedOnce[1].text)
        assertEquals("Segunda linha", parsedOnce[1].providerTranslationText)

        // Re-translate to Spanish: must NOT duplicate lines.
        val secondDoc = AiLyricsDocumentParser.parse(translatedOnce)
        assertEquals(2, secondDoc.segments.size)
        assertEquals("First line", secondDoc.segments[0].text)
        assertEquals("Second line", secondDoc.segments[1].text)

        val translatedTwice = secondDoc.rebuild(mapOf(0 to "Primera línea", 1 to "Segunda línea"))
        val parsedTwice = LrcParser.parsePlainLyrics(translatedTwice)
        assertEquals(2, parsedTwice.size)
        assertEquals("Primera línea", parsedTwice[0].providerTranslationText)
        assertEquals("Segunda línea", parsedTwice[1].providerTranslationText)
    }

    @Test
    fun `TranslatorLanguages resolves compound locales and stale codes safely`() {
        val languages = listOf(
            TranslatorLang("Afrikaans", "AFRIKAANS"),
            TranslatorLang("Chinese (Simplified)", "CHINESE_SIMPLIFIED"),
            TranslatorLang("Chinese (Traditional)", "CHINESE_TRADITIONAL"),
            TranslatorLang("English", "ENGLISH"),
            TranslatorLang("Portuguese", "PORTUGUESE"),
        )

        assertEquals(
            "CHINESE_SIMPLIFIED",
            TranslatorLanguages.resolveDefaultLanguageCode(Locale.SIMPLIFIED_CHINESE, languages),
        )
        assertEquals(
            "CHINESE_TRADITIONAL",
            TranslatorLanguages.resolveDefaultLanguageCode(Locale.TRADITIONAL_CHINESE, languages),
        )
        assertEquals(
            "PORTUGUESE",
            TranslatorLanguages.resolveDefaultLanguageCode(Locale("pt", "BR"), languages),
        )
        assertEquals(
            "CHINESE_SIMPLIFIED",
            TranslatorLanguages.resolveValidLanguageCode("CHINESE", Locale.US, languages),
        )
        assertEquals(
            "ENGLISH",
            TranslatorLanguages.resolveValidLanguageCode("UNKNOWN_CODE", Locale("xx", "YY"), languages),
        )
    }

    @Test
    fun `LyricsTranslator parses markers with spacing or fullwidth brackets and uses binary split on mismatch`() = runBlocking {
        // Tolerant parsing with spaces and fullwidth CJK brackets
        val noisy = "[ [ 0 ] ] Olá mundo\n【【1】】Boa noite"
        val parsed = LyricsTranslator.splitTranslatedBatch(noisy, expectedSize = 2)
        assertNotNull(parsed)
        assertEquals(listOf("Olá mundo", "Boa noite"), parsed)

        // Binary split fallback (4 items -> 1 failed batch + 2 halves = 3 calls, NOT 1 + 4 = 5 line-by-line calls)
        val batch = listOf(
            AiLyricsSegment(0, "One"),
            AiLyricsSegment(1, "Two"),
            AiLyricsSegment(2, "Three"),
            AiLyricsSegment(3, "Four"),
        )
        var calls = 0
        val out = mutableMapOf<Int, String>()
        LyricsTranslator.translateBatchWithTransport(
            batch = batch,
            targetIso = "pt",
            out = out,
            interRequestDelayMs = 0L,
            transport = { payload, _ ->
                calls++
                if (calls == 1) {
                    // Corrupted response missing markers on first 4-item attempt
                    "corrupted unsplit output"
                } else if (payload.contains("One")) {
                    "[[0]] Um\n[[1]] Dois"
                } else {
                    "[[0]] Três\n[[1]] Quatro"
                }
            },
        )
        assertEquals(3, calls)
        assertEquals(mapOf(0 to "Um", 1 to "Dois", 2 to "Três", 3 to "Quatro"), out)
    }

    @Test
    fun `LyricsTranslator propagates HTTP 429 immediately without cascading requests`() = runBlocking {
        val batch = listOf(
            AiLyricsSegment(0, "Line 1"),
            AiLyricsSegment(1, "Line 2"),
        )
        var calls = 0
        try {
            LyricsTranslator.translateBatchWithTransport(
                batch = batch,
                targetIso = "pt",
                out = mutableMapOf(),
                interRequestDelayMs = 0L,
                transport = { _, _ ->
                    calls++
                    throw GoogleTranslateRateLimitException("Google Translate HTTP 429")
                },
            )
            fail("Expected GoogleTranslateRateLimitException")
        } catch (e: GoogleTranslateRateLimitException) {
            assertEquals(1, calls)
        }
    }

    @Test
    fun `AiTextService retries without reasoning and response_format on generic HTTP 400 and 422`() = runBlocking {
        for (status in listOf(400, 422)) {
            val body = AiTextService.buildChatCompletionBody(
                model = "openrouter/free",
                systemPrompt = "sys",
                userPrompt = "user",
                temperature = 0.15,
                maxTokens = 1024,
                jsonMode = true,
            )
            assertTrue(body.has("reasoning"))
            assertTrue(body.has("response_format"))

            var attempts = 0
            val capturedBodies = mutableListOf<JSONObject>()
            val result = AiTextService.executeWithOptionalParamRetry(body) { payload ->
                attempts++
                capturedBodies.add(JSONObject(payload.toString()))
                if (attempts == 1) {
                    throw AiServiceException("AI API failed ($status): Provider returned error", status = status)
                }
                """{"lines":[{"id":0,"text":"Olá"}]}"""
            }

            assertEquals(2, attempts)
            assertTrue(capturedBodies[0].has("reasoning"))
            assertTrue(capturedBodies[0].has("response_format"))
            assertFalse(capturedBodies[1].has("reasoning"))
            assertFalse(capturedBodies[1].has("response_format"))
            assertEquals("""{"lines":[{"id":0,"text":"Olá"}]}""", result)
        }
    }

    @Test
    fun `AiTextService parseTranslationById strips think blocks and markdown fences`() {
        val rawWithThink = """
            <think>
            Let me carefully analyze this JSON structure { "draft": true } before answering.
            </think>
            ```json
            {"lines":[{"id":0,"text":"Olá mundo"},{"id":1,"text":"Boa noite"}]}
            ```
        """.trimIndent()

        val parsed = AiTextService.parseTranslationById(rawWithThink, setOf(0, 1))
        assertEquals(mapOf(0 to "Olá mundo", 1 to "Boa noite"), parsed)
    }
}
