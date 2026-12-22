package re.muwmix.yuma.ai

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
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
                    AiTextService.withModelFallback(attempts(AiProvider.OPENROUTER, "a/alpha")) { models ->
                        val model = models.single()
                        tried += model
                        if (model == "a/alpha") throw AiServiceException("fora", status = status)
                        "ok"
                    }
                assertEquals("ok", result)
                assertEquals(listOf("a/alpha", "openrouter/free"), tried)
            }
        }

    @Test
    fun crowdedGeminiTriesEveryModelButStopsAtTheSecondTimeout() =
        runTest {
            for ((status, expected) in listOf(503 to 4, 408 to 2)) {
                var count = 0
                runCatching {
                    AiTextService.withModelFallback<String>(attempts(AiProvider.GEMINI, "", AiTask.SMART)) {
                        count++
                        throw AiServiceException("erro", status = status)
                    }
                }
                assertEquals(expected, count)
            }
            assertTrue(AiTextService.apiException(503, "{}", provider = AiProvider.GEMINI).message.orEmpty().contains("lotado"))
        }

    @Test
    fun busyModelGoesToTheEndOfTheLineForAFewMinutes() =
        runTest {
            var now = 0L
            val busy = AiTextService.BusyModels { now }
            val line = listOf(listOf("a"), listOf("b"), listOf("c"))
            suspend fun tried(): List<String> {
                val tried = mutableListOf<String>()
                AiTextService.withModelFallback(line, busy) { models ->
                    tried += models.single()
                    if (models.single() == "a") throw AiServiceException("lotado", status = 503)
                }
                return tried
            }
            assertEquals(listOf("a", "b"), tried())
            assertEquals(listOf("b"), tried())
            now += 4 * 60_000L
            assertEquals(listOf("a", "b"), tried())
        }

    @Test
    fun slowModelGetsARivalAndTheFirstAnswerWins() =
        runTest {
            val busy = AiTextService.BusyModels { 0L }
            val line = listOf(listOf("slow"), listOf("fast"), listOf("spare"))
            val started = mutableListOf<String>()
            suspend fun ask() =
                AiTextService.withModelFallback(line, busy, hedgeAfterMs = 7_000) { models ->
                    started += models.single()
                    delay(if (models.single() == "slow") 25_000 else 3_000)
                    models.single()
                }
            assertEquals("fast", ask())
            assertEquals(10_000L, currentTime)
            assertEquals(listOf("slow", "fast"), started)
            // O pedido seguinte já começa por quem respondeu.
            started.clear()
            assertEquals("fast", ask())
            assertEquals(listOf("fast"), started)
        }

    @Test
    fun eachAttemptRunsOnceAndOtherErrorsDoNotRetry() =
        runTest {
            suspend fun countAttempts(
                model: String,
                status: Int,
            ): Int {
                var count = 0
                runCatching {
                    AiTextService.withModelFallback<String>(attempts(AiProvider.OPENROUTER, model)) {
                        count++
                        throw AiServiceException("erro", status = status)
                    }
                }
                return count
            }
            assertEquals(1, countAttempts("a/alpha", 401))
            assertEquals(2, countAttempts("openrouter/free", 429))
            assertEquals(2, countAttempts("openrouter/free", 408))
        }

    private fun attempts(
        provider: AiProvider,
        model: String,
        task: AiTask = AiTask.FAST,
    ) = AiTextService.modelAttempts(provider, model, task)

    @Test
    fun automaticModelTriesTheFixedFreeListBeforeTheRandomRouter() {
        for (automatic in listOf("", "openrouter/free", "gemini-3.5-flash-lite")) {
            assertEquals(
                listOf(AiTextService.FastFreeModels, listOf("openrouter/free")),
                attempts(AiProvider.OPENROUTER, automatic),
            )
        }
        // Para escolher músicas os enxutos ficam de reserva, e entram sem esperar o estouro do tempo.
        assertEquals(
            listOf(AiTextService.SmartFreeModels, AiTextService.FastFreeModels, listOf("openrouter/free")),
            attempts(AiProvider.OPENROUTER, "", AiTask.SMART),
        )
        assertEquals(12_000L, AiTextService.hedgeDelayMs(AiProvider.OPENROUTER, AiTask.SMART))
        assertEquals(null, AiTextService.hedgeDelayMs(AiProvider.OPENROUTER, AiTask.FAST))
        // O OpenRouter aceita no máximo três modelos por pedido.
        assertTrue(AiTextService.FastFreeModels.size <= 3 && AiTextService.SmartFreeModels.size <= 3)
        assertTrue((AiTextService.FastFreeModels + AiTextService.SmartFreeModels).all { it.endsWith(":free") })
    }

    @Test
    fun geminiUsesItsOwnModelsAndIgnoresAnOpenRouterChoice() {
        assertEquals(
            listOf(listOf("gemini-3.5-flash-lite"), listOf("gemini-3.1-flash-lite"), listOf("gemini-3.6-flash")),
            attempts(AiProvider.GEMINI, "a/alpha"),
        )
        assertEquals(
            listOf("gemini-3.8-flash", "gemini-helium", "gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite").map { listOf(it) },
            attempts(AiProvider.GEMINI, "gemini-3.8-flash", AiTask.SMART),
        )
    }

    @Test
    fun geminiPayloadUsesReasoningEffortInsteadOfOpenRouterFields() {
        val json =
            AiTextService.buildChatCompletionBody(
                model = "gemini-3.5-flash-lite",
                systemPrompt = "sys",
                userPrompt = "user",
                temperature = 0.3,
                maxTokens = 512,
                provider = AiProvider.GEMINI,
            )
        assertEquals("minimal", json.getString("reasoning_effort"))
        assertFalse(json.has("reasoning"))
        assertFalse(json.has("models"))
    }

    @Test
    fun alternativesGoInTheSameOpenRouterRequest() {
        val json =
            AiTextService.buildChatCompletionBody(
                model = AiTextService.FastFreeModels.first(),
                systemPrompt = "sys",
                userPrompt = "user",
                temperature = 0.3,
                maxTokens = 512,
                alternatives = AiTextService.FastFreeModels.drop(1),
            )
        val models = json.getJSONArray("models")
        assertEquals(AiTextService.FastFreeModels, List(models.length()) { models.getString(it) })
        assertFalse(json.getJSONObject("reasoning").getBoolean("enabled"))
    }

    @Test
    fun geminiRejectedKeyIsRecognisedEvenAsHttp400InsideAList() {
        // Resposta real do Gemini para uma chave inválida.
        val raw = """[{"error":{"code":400,"message":"Please pass a valid API key","status":"INVALID_ARGUMENT"}}]"""
        assertTrue(AiTextService.apiException(400, raw, provider = AiProvider.GEMINI).isKeyRejected)
        assertFalse(AiTextService.apiException(400, raw).isKeyRejected)
        assertTrue(AiTextService.apiException(503, "{}", provider = AiProvider.GEMINI).isTransient)
        assertTrue(AiTextService.apiException(429, "{}", provider = AiProvider.GEMINI).message.orEmpty().contains("Gemini"))
    }

    @Test
    fun geminiModelListKeepsOnlyFreeTextModels() {
        val ids =
            listOf(
                "models/gemini-3.5-flash-lite", "models/gemini-helium", "models/gemini-4-carbon", "models/gemini-2.5-pro",
                "models/gemini-3.8-flash-tts", "models/gemini-3.1-flash-image", "models/gemini-3.1-flash-live-preview",
                "models/gemini-omni-flash", "models/lyria-4",
            )
        val raw = ids.joinToString(prefix = """{"data":[""", postfix = "]}") { """{"id":"$it"}""" }
        assertEquals(
            listOf("", "gemini-helium", "gemini-3.5-flash-lite"),
            AiTextService.parseGeminiChatModels(raw).map { it.id },
        )
    }

    @Test
    fun keyFormatTellsTheProvider() {
        assertEquals(AiProvider.OPENROUTER, AiProvider.ofKey(" sk-or-v1-abc "))
        assertEquals(AiProvider.GEMINI, AiProvider.ofKey("AIzaTest"))
        assertEquals(null, AiProvider.ofKey("outra"))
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
    fun emptyAnswerTriesTheNextModel() =
        kotlinx.coroutines.test.runTest {
            val tried = mutableListOf<String>()
            val answer =
                AiTextService.withModelFallback(listOf(listOf("vazio"), listOf("bom"))) { models ->
                    tried += models
                    val content = if ("vazio" in models) "null" else "\"OK\""
                    AiTextService.parseChatContent("""{"choices":[{"message":{"content":$content}}]}""")
                }
            assertEquals("OK", answer)
            assertEquals(listOf("vazio", "bom"), tried)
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
