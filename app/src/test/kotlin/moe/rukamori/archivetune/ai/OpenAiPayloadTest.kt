package moe.rukamori.archivetune.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiPayloadTest {
    private fun body(model: String, jsonMode: Boolean = false) =
        AiTextService.buildChatCompletionBody(
            model = model,
            systemPrompt = "sys",
            userPrompt = "user",
            temperature = 0.3,
            maxTokens = 512,
            jsonMode = jsonMode,
        )

    @Test
    fun reasoningModelsUseMaxCompletionTokensWithoutTemperature() {
        listOf("o1", "o1-mini", "o3", "o3-mini", "o4-mini", "gpt-5", "gpt-5-mini", "gpt-5.1").forEach { model ->
            val json = body(model)
            assertEquals(model, 512, json.getInt("max_completion_tokens"))
            assertFalse(model, json.has("temperature"))
            assertFalse(model, json.has("max_tokens"))
        }
    }

    @Test
    fun chatModelsKeepTemperatureAndUseMaxCompletionTokens() {
        listOf("gpt-4o", "gpt-4o-mini", "gpt-4.1").forEach { model ->
            val json = body(model)
            assertEquals(512, json.getInt("max_completion_tokens"))
            assertEquals(0.3, json.getDouble("temperature"), 0.0001)
            assertFalse(json.has("max_tokens"))
        }
    }

    @Test
    fun jsonModeAddsResponseFormat() {
        val json = body("gpt-4o", jsonMode = true)
        assertEquals("json_object", json.getJSONObject("response_format").getString("type"))
        assertFalse(body("gpt-4o").has("response_format"))
    }

    @Test
    fun isReasoningModelDoesNotMatchLookalikes() {
        assertTrue(AiTextService.isReasoningModel("o3-mini"))
        assertTrue(AiTextService.isReasoningModel("GPT-5-nano"))
        assertFalse(AiTextService.isReasoningModel("gpt-4o"))
        assertFalse(AiTextService.isReasoningModel("o10-preview"))
        assertFalse(AiTextService.isReasoningModel("gpt-50"))
    }

    @Test
    fun chatModelFilterDropsNonChatModels() {
        val raw =
            """
            {"data":[
              {"id":"gpt-4o"},{"id":"gpt-4o-mini"},{"id":"o3-mini"},{"id":"gpt-5"},
              {"id":"whisper-1"},{"id":"tts-1-hd"},{"id":"dall-e-3"},{"id":"text-embedding-3-small"},
              {"id":"omni-moderation-latest"},{"id":"babbage-002"},{"id":"davinci-002"},{"id":"sora-2"},
              {"id":"gpt-4o-realtime-preview"},{"id":"gpt-4o-audio-preview"},{"id":"gpt-4o-transcribe"},
              {"id":"gpt-image-1"},{"id":"gpt-3.5-turbo-instruct"},{"id":""}
            ]}
            """.trimIndent()
        val ids = AiTextService.parseChatModels(raw).map { it.id }
        assertEquals(listOf("gpt-4o", "gpt-4o-mini", "gpt-5", "o3-mini"), ids)
    }

    @Test
    fun translationByIdMergesPartialAndReorderedResponses() {
        val raw = """{"lines":[{"id":3,"text":"três"},{"id":1,"text":"um"},{"id":99,"text":"extra"},{"id":2,"text":""}]}"""
        val result = AiTextService.parseTranslationById(raw, setOf(1, 2, 3))
        assertEquals(mapOf(1 to "um", 3 to "três"), result)
    }

    @Test
    fun translationByIdAcceptsFencedBareArray() {
        val raw = "```json\n[{\"id\":0,\"text\":\"olá\"}]\n```"
        assertEquals(mapOf(0 to "olá"), AiTextService.parseTranslationById(raw, setOf(0)))
    }

    @Test
    fun translationByIdReturnsEmptyOnGarbage() {
        assertTrue(AiTextService.parseTranslationById("not json at all", setOf(0)).isEmpty())
    }
}
