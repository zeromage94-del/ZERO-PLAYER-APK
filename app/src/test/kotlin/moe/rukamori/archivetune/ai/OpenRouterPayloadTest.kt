package moe.rukamori.archivetune.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRouterPayloadTest {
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
    fun endpointsPointToOpenRouter() {
        assertEquals("https://openrouter.ai/api/v1/chat/completions", AiTextService.ChatEndpoint)
        assertEquals("https://openrouter.ai/api/v1/models", AiTextService.ModelsEndpoint)
        assertEquals("openrouter/free", AiTextService.DefaultModel)
    }

    @Test
    fun payloadUsesMaxTokensAndTemperature() {
        val json = body("meta-llama/llama-3.3-70b-instruct:free")
        assertEquals(512, json.getInt("max_tokens"))
        assertEquals(0.3, json.getDouble("temperature"), 0.0001)
        assertFalse(json.has("max_completion_tokens"))
    }

    @Test
    fun jsonModeAddsResponseFormat() {
        val json = body("openrouter/free", jsonMode = true)
        assertEquals("json_object", json.getJSONObject("response_format").getString("type"))
        assertFalse(body("openrouter/free").has("response_format"))
    }

    @Test
    fun modelListKeepsOnlyFreeChatModels() {
        val raw =
            """
            {"data":[
              {"id":"z/zeta:free","name":"Zeta","pricing":{"prompt":"0","completion":"0"}},
              {"id":"a/alpha","name":"Alpha","pricing":{"prompt":"0","completion":"0"},"architecture":{"output_modalities":["text"]}},
              {"id":"b/instruct:free","name":"Beta Instruct"},
              {"id":"paid/model","pricing":{"prompt":"0.000001","completion":"0.000002"}},
              {"id":"half/free","pricing":{"prompt":"0","completion":"0.000002"}},
              {"id":"openrouter/auto","pricing":{"prompt":"-1","completion":"-1"}},
              {"id":"no/pricing"},
              {"id":"g/painter:free","architecture":{"output_modalities":["image","text"]}},
              {"id":"g/flash-image:free"},{"id":"o/tts-1:free"},{"id":"n/embed-v2:free"},
              {"id":"gpt-4o","pricing":{"prompt":"0","completion":"0"}},
              {"id":"openrouter/free","pricing":{"prompt":"0","completion":"0"}},
              {"id":""}
            ]}
            """.trimIndent()
        val ids = AiTextService.parseFreeChatModels(raw).map { it.id }
        assertEquals(listOf("openrouter/free", "a/alpha", "b/instruct:free", "z/zeta:free"), ids)
    }

    @Test
    fun blankOrLegacyModelFallsBackToFreeRouter() {
        assertEquals("openrouter/free", AiTextService.effectiveModel(""))
        assertEquals("openrouter/free", AiTextService.effectiveModel("gpt-4o"))
        assertEquals("a/alpha", AiTextService.effectiveModel(" a/alpha "))
    }

    @Test
    fun missingOrCrowdedModelRetriesOnFreeRouter() =
        runTest {
            for (status in listOf(404, 408, 429)) {
                val tried = mutableListOf<String>()
                val result =
                    AiTextService.withFreeFallback("a/alpha") { model ->
                        tried += model
                        if (model == "a/alpha") throw AiServiceException("fora", status = status)
                        "ok"
                    }
                assertEquals("ok", result)
                assertEquals(listOf("a/alpha", "openrouter/free"), tried)
            }
        }

    @Test
    fun otherErrorsAndTheFreeRouterItselfDoNotRetry() =
        runTest {
            suspend fun attempts(
                model: String,
                status: Int,
            ): Int {
                var count = 0
                runCatching {
                    AiTextService.withFreeFallback<String>(model) {
                        count++
                        throw AiServiceException("erro", status = status)
                    }
                }
                return count
            }
            assertEquals(1, attempts("a/alpha", 401))
            assertEquals(1, attempts("openrouter/free", 429))
            assertEquals(2, attempts("openrouter/free", 408))
        }

    @Test
    fun aModelThatNeverAnswersEndsWithAClearMessage() =
        runTest {
            val error =
                runCatching {
                    AiTextService.withinAttemptTime { kotlinx.coroutines.awaitCancellation() }
                }.exceptionOrNull() as AiServiceException
            assertEquals(408, error.status)
            assertEquals(AiTextService.TimeoutMessage, error.message)
            assertEquals(true, error.isTransient)
            assertEquals(false, error.isKeyRejected)
        }

    @Test
    fun rateLimitInsideSuccessfulResponseHasClearPortugueseMessage() {
        val error =
            runCatching {
                AiTextService.parseChatContent("""{"error":{"code":429,"message":"Rate limit exceeded"}}""")
            }.exceptionOrNull() as AiServiceException
        assertTrue(error.isRateLimit)
        assertTrue(error.message.orEmpty().contains("Limite de uso gratuito"))
    }

    @Test
    fun contentIsReadAndNullContentIsRejected() {
        assertEquals("OK", AiTextService.parseChatContent("""{"choices":[{"message":{"content":"OK"}}]}"""))
        assertTrue(
            runCatching { AiTextService.parseChatContent("""{"choices":[{"message":{"content":null}}]}""") }.isFailure,
        )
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
