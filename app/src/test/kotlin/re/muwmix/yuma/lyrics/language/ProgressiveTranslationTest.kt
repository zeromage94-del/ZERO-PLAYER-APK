package re.muwmix.yuma.lyrics.language

import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.ai.AiLyricsDocumentParser
import re.muwmix.yuma.ai.AiLyricsTranslator
import re.muwmix.yuma.ai.AiServiceConfig
import re.muwmix.yuma.ai.AiServiceException
import re.muwmix.yuma.ai.AiTextService
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressiveTranslationTest {
    private val document = AiLyricsDocumentParser.parse("[00:01.00] One\n[00:02.00] Two")
    private val config = AiServiceConfig(apiKey = "test", model = "")

    @Before
    fun setUp() = mockkObject(AiTextService)

    @After
    fun tearDown() = unmockkAll()

    private fun mockAi(answer: suspend (Map<Int, String>) -> Map<Int, String>) {
        coEvery { AiTextService.translateLines(any(), any(), any(), any()) } coAnswers { answer(thirdArg()) }
    }

    @Test
    fun `lyrics already in the device language are not sent to the AI`() {
        val (first, second) = document.segments.map { it.id }
        assertTrue(isAlreadyInTargetLanguage(document, mapOf(first to "one!", second to "Two")))
        assertFalse(isAlreadyInTargetLanguage(document, mapOf(first to "Um", second to "Two")))
        assertFalse(isAlreadyInTargetLanguage(document, emptyMap()))
    }

    @Test
    fun `standard translation appears first and the AI lines replace it`() = runTest {
        val shown = mutableListOf<String>()
        val result =
            translateOverStandard(
                document = document,
                targetLanguage = "PORTUGUESE",
                standard = {
                    delay(300)
                    mapOf(0 to "Um", 1 to "Dois")
                },
                ai = { onProgress ->
                    delay(2_000)
                    onProgress(mapOf(0 to "Uma"))
                    delay(2_000)
                    mapOf(0 to "Uma", 1 to "Duas")
                },
                onPartial = { shown += it },
            )
        assertEquals(document.rebuild(mapOf(0 to "Um", 1 to "Dois")), shown[0])
        assertEquals(document.rebuild(mapOf(0 to "Uma", 1 to "Dois")), shown[1])
        assertEquals(document.rebuild(mapOf(0 to "Uma", 1 to "Duas")), result.lyrics)
        assertTrue(result.isAllFromAi)
    }

    @Test
    fun `line the AI skipped keeps the standard translation and is not marked as complete`() = runTest {
        val result =
            translateOverStandard(
                document = document,
                targetLanguage = "PORTUGUESE",
                standard = {
                    delay(1_000)
                    mapOf(0 to "Um", 1 to "Dois")
                },
                ai = { mapOf(1 to "Duas") },
                onPartial = {},
            )
        assertEquals(document.rebuild(mapOf(0 to "Um", 1 to "Duas")), result.lyrics)
        assertFalse(result.isAllFromAi)
    }

    @Test
    fun `standard translator failure does not stop the AI`() = runTest {
        val result =
            translateOverStandard(
                document = document,
                targetLanguage = "PORTUGUESE",
                standard = { throw IOException("429") },
                ai = {
                    delay(500)
                    mapOf(0 to "Uma", 1 to "Duas")
                },
                onPartial = {},
            )
        assertTrue(result.isAllFromAi)
    }

    @Test
    fun `a stuck batch does not hold the lines that arrived beyond the total limit`() = runTest {
        val long = AiLyricsDocumentParser.parse((1..60).joinToString("\n") { "Line number $it" })
        mockAi { lines -> if (0 in lines) lines.mapValues { "t${it.key}" } else awaitCancellation() }

        val translated = AiLyricsTranslator().translate(config, long, "PORTUGUESE")

        assertEquals(AiLyricsTranslator.TotalTimeoutMs, currentTime)
        assertEquals("t0", translated[0])
        assertTrue(translated.size < long.segments.size)
    }

    @Test
    fun `no answer at all ends in a transient error within the total limit`() = runTest {
        mockAi { awaitCancellation() }
        val error = runCatching { AiLyricsTranslator().translate(config, document, "PORTUGUESE") }.exceptionOrNull()
        assertTrue((error as AiServiceException).isTransient)
        assertEquals(AiLyricsTranslator.TotalTimeoutMs, currentTime)
    }

    @Test
    fun `repeated chorus is sent once and applied to every repetition`() = runTest {
        val chorus = AiLyricsDocumentParser.parse("Hey\nVerse\nHey")
        val sent = mutableListOf<Map<Int, String>>()
        mockAi { lines ->
            sent += lines
            lines.mapValues { it.value.uppercase() + "!" }
        }
        val translated = AiLyricsTranslator().translate(config, chorus, "PORTUGUESE")
        assertEquals(listOf(mapOf(0 to "Hey", 1 to "Verse")), sent)
        assertEquals(mapOf(0 to "HEY!", 2 to "HEY!", 1 to "VERSE!"), translated)
    }

    @Test
    fun `rejected key stops everything at once`() = runTest {
        mockAi { throw AiServiceException("no", status = 401) }
        val error = runCatching { AiLyricsTranslator().translate(config, document, "PORTUGUESE") }.exceptionOrNull()
        assertTrue((error as AiServiceException).isKeyRejected)
    }
}
