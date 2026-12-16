/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit

class AiServiceException(
    message: String,
    cause: Throwable? = null,
    val status: Int? = null,
) : Exception(message, cause) {
    /** Limite temporário da cota grátis: a chave continua válida. */
    val isRateLimit: Boolean
        get() = status == 429

    /** Cota ou demora: passa sozinho, a chave continua válida. */
    val isTransient: Boolean
        get() = isRateLimit || status == 408

    /** O OpenRouter recusou a própria chave. */
    val isKeyRejected: Boolean
        get() = status == 401 || status == 403
}

/** Cliente de IA exclusivo do OpenRouter, restrito aos modelos gratuitos (Chat Completions). */
object AiTextService {
    internal const val ChatEndpoint = "https://openrouter.ai/api/v1/chat/completions"
    internal const val ModelsEndpoint = "https://openrouter.ai/api/v1/models"
    private const val AppReferer = "https://github.com/zeromage94-del/ZERO-PLAYER-APK"
    private const val AppTitle = "Zero Player"

    /** Roteador gratuito do OpenRouter: escolhe um modelo grátis que esteja no ar. */
    internal const val DefaultModel = "openrouter/free"

    /** Status em que vale repetir o pedido no [DefaultModel]: modelo retirado do ar, lento ou lotado. */
    private val FallbackStatuses = setOf(404, 408, 429)

    /**
     * Tempo total de uma tentativa. O readTimeout não basta: enquanto o modelo pensa, o OpenRouter
     * manda sinais de vida que o reiniciam, e a espera não acabava nunca.
     */
    private const val AttemptTimeoutMs = 60_000L

    internal const val TimeoutMessage = "A IA gratuita demorou demais para responder. Tente de novo em instantes."

    internal const val RateLimitMessage =
        "Limite de uso gratuito do OpenRouter atingido. Aguarde alguns minutos e tente de novo."

    private val client =
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(20, TimeUnit.SECONDS)
                    readTimeout(60, TimeUnit.SECONDS)
                    writeTimeout(60, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
        }

    /** Chamada real à API: falha com [AiServiceException] se a chave/modelo não responderem. */
    suspend fun test(config: AiServiceConfig) {
        val response =
            complete(
                config = config,
                systemPrompt = "You are a health check endpoint. Reply with OK only.",
                userPrompt = "Reply exactly OK.",
                temperature = 0.0,
                // Muitos modelos grátis raciocinam antes de responder e gastam tokens com isso.
                maxTokens = 2048,
            ).trim()
        val cleaned = stripThinkingAndCodeFences(response).trim().trimEnd('.', '!', ' ')
        if (!cleaned.equals("OK", ignoreCase = true) && !cleaned.uppercase().contains("OK")) {
            throw AiServiceException("AI API returned an unexpected test response")
        }
    }

    /**
     * Traduz linhas identificadas por ID. Linhas ausentes na resposta ficam fora do mapa
     * (o chamador mantém o original); só falha se a resposta não trouxer nenhuma linha válida.
     */
    suspend fun translateLines(
        config: AiServiceConfig,
        targetLanguage: String,
        lines: Map<Int, String>,
        formatName: String,
    ): Map<Int, String> {
        if (lines.isEmpty()) return emptyMap()
        val payload = JSONArray()
        lines.forEach { (id, text) -> payload.put(JSONObject().put("id", id).put("text", text)) }
        val response =
            complete(
                config = config,
                systemPrompt =
                    """
                    You are an expert song lyrics translator.
                    Translate the "text" of each input item into $targetLanguage with natural, accurate lyric phrasing.
                    Preserve meaning, tone, profanity level, names, repeated hooks, and line-level intent.
                    Do not add timestamps, XML, markdown, explanations, or extra items.
                    Return only a JSON object in the form {"lines":[{"id":<same id>,"text":"<translation>"}]}.
                    Keep every id exactly as received. The caller will reconstruct the $formatName lyrics container separately.
                    """.trimIndent(),
                userPrompt = payload.toString(),
                temperature = 0.15,
                maxTokens = 8192,
                jsonMode = true,
            )
        val translated = parseTranslationById(response, lines.keys)
        if (translated.isEmpty()) throw AiServiceException("AI response did not contain any translated line")
        return translated
    }

    suspend fun complete(
        config: AiServiceConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.2,
        maxTokens: Int = 4096,
        jsonMode: Boolean = false,
    ): String {
        if (!config.canCallApi) throw AiServiceException(MissingKeyMessage)
        return withFreeFallback(config.model) { model ->
            val body =
                buildChatCompletionBody(
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    jsonMode = jsonMode,
                )
            executeWithOptionalParamRetry(body) { payload ->
                postChatCompletion(config.apiKey, payload)
            }
        }
    }

    /**
     * Modelos gratuitos do OpenRouter frequentemente devolvem HTTP 400/422 genérico quando
     * recebem `reasoning` ou `response_format`. Nesses casos, remove esses parâmetros opcionais
     * e tenta mais uma vez.
     */
    internal suspend fun executeWithOptionalParamRetry(
        body: JSONObject,
        post: suspend (JSONObject) -> String,
    ): String {
        return try {
            post(body)
        } catch (e: AiServiceException) {
            if (e.status != 400 && e.status != 422) throw e
            val removable = LinkedHashSet<String>()
            RetryStrippedParameters.filterTo(removable) { body.has(it) }
            OptionalParameters.filterTo(removable) { body.has(it) && e.message.orEmpty().contains(it, ignoreCase = true) }
            if (removable.isEmpty()) throw e
            removable.forEach(body::remove)
            post(body)
        }
    }

    /**
     * Executa [block] com o modelo salvo e, se ele sumiu (404), demorou (408) ou lotou (429), com
     * [DefaultModel]. O próprio [DefaultModel] ganha uma segunda chance quando demora: ele sorteia
     * outro modelo a cada pedido.
     */
    internal suspend fun <T> withFreeFallback(
        savedModel: String,
        block: suspend (model: String) -> T,
    ): T {
        val model = effectiveModel(savedModel)
        return try {
            block(model)
        } catch (e: AiServiceException) {
            if (e.status !in FallbackStatuses || (model == DefaultModel && e.status != 408)) throw e
            block(DefaultModel)
        }
    }

    /** IDs do OpenRouter têm sempre `autor/modelo`; qualquer outra coisa é resto de provedor antigo. */
    internal fun effectiveModel(savedModel: String): String =
        savedModel.trim().takeIf { isOpenRouterModelId(it) } ?: DefaultModel

    internal fun isOpenRouterModelId(id: String): Boolean = id.indexOf('/') in 1 until id.length - 1

    suspend fun fetchModels(config: AiServiceConfig): List<AiModelOption> {
        if (!config.canCallApi) throw AiServiceException(MissingKeyMessage)
        val response =
            client.get(ModelsEndpoint) {
                openRouterHeaders(config.apiKey)
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
        return parseFreeChatModels(raw)
    }

    private suspend fun postChatCompletion(
        apiKey: String,
        body: JSONObject,
    ): String = withinAttemptTime { requestChatCompletion(apiKey, body) }

    internal suspend fun withinAttemptTime(request: suspend () -> String): String =
        try {
            withTimeoutOrNull(AttemptTimeoutMs) { request() }
        } catch (e: SocketTimeoutException) {
            null
        } ?: throw AiServiceException(TimeoutMessage, status = 408)

    private suspend fun requestChatCompletion(
        apiKey: String,
        body: JSONObject,
    ): String {
        val response =
            client.post(ChatEndpoint) {
                openRouterHeaders(apiKey)
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
        return parseChatContent(raw)
    }

    private fun HttpRequestBuilder.openRouterHeaders(apiKey: String) {
        header("Authorization", "Bearer ${apiKey.trim()}")
        header("HTTP-Referer", AppReferer)
        header("X-Title", AppTitle)
    }

    /** O OpenRouter pode responder HTTP 200 com o erro do provedor dentro do corpo. */
    internal fun parseChatContent(raw: String): String {
        val json = JSONObject(raw)
        val choice = json.optJSONArray("choices")?.optJSONObject(0)
        val error = json.optJSONObject("error") ?: choice?.optJSONObject("error")
        if (error != null) throw apiException(error.optInt("code", 502), raw, error.optString("message"))
        val message = choice?.optJSONObject("message")
        return message
            ?.takeUnless { it.isNull("content") }
            ?.optString("content")
            ?.takeIf { it.isNotBlank() }
            ?: throw AiServiceException("AI API returned an empty response")
    }

    internal fun buildChatCompletionBody(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        jsonMode: Boolean = false,
    ): JSONObject {
        val messages =
            JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt))
                .put(JSONObject().put("role", "user").put("content", userPrompt))
        val body =
            JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("max_tokens", maxTokens)
                .put("temperature", temperature)
                // Traduzir não exige raciocínio longo, que é o que mais atrasa os modelos grátis.
                .put("reasoning", JSONObject().put("effort", "low"))
        if (jsonMode) body.put("response_format", JSONObject().put("type", "json_object"))
        return body
    }

    /** Só modelos de chat com custo zero, com o roteador [DefaultModel] sempre no topo. */
    internal fun parseFreeChatModels(raw: String): List<AiModelOption> {
        val data = JSONObject(raw).optJSONArray("data") ?: return listOf(DefaultModelOption)
        val models =
            buildList {
                for (i in 0 until data.length()) {
                    val model = data.optJSONObject(i) ?: continue
                    val id = model.optString("id").trim()
                    if (id == DefaultModel || !isOpenRouterModelId(id)) continue
                    if (!isFreeModel(id, model.optJSONObject("pricing")) || !isChatModel(id, model)) continue
                    add(AiModelOption(id = id, displayName = model.optString("name").ifBlank { id }))
                }
            }
        return listOf(DefaultModelOption) + models.distinctBy { it.id }.sortedBy { it.displayName.lowercase(Locale.ROOT) }
    }

    private fun isFreeModel(
        id: String,
        pricing: JSONObject?,
    ): Boolean = id.endsWith(":free") || (pricing.isZero("prompt") && pricing.isZero("completion"))

    private fun JSONObject?.isZero(field: String): Boolean =
        this?.optString(field)?.trim()?.toBigDecimalOrNull()?.signum() == 0

    /** O catálogo também traz imagem, áudio e embeddings, que não respondem em texto. */
    private fun isChatModel(
        id: String,
        model: JSONObject,
    ): Boolean {
        val normalized = id.lowercase(Locale.ROOT)
        if (NonChatMarkers.any { normalized.contains(it) }) return false
        val outputs = model.optJSONObject("architecture")?.optJSONArray("output_modalities") ?: return true
        return outputs.length() == 1 && outputs.optString(0) == "text"
    }

    /** Remove blocos `<think>...</think>` e cercas markdown ```json ... ``` antes do parse JSON. */
    internal fun stripThinkingAndCodeFences(raw: String): String {
        var cleaned = raw.replace(THINK_BLOCK_REGEX, "")
        val strayCloseThink = cleaned.indexOf("</think>", ignoreCase = true)
        if (strayCloseThink >= 0) {
            cleaned = cleaned.substring(strayCloseThink + "</think>".length)
        }
        cleaned = cleaned.trim()
        val fencedMatch = CODE_FENCE_REGEX.find(cleaned)
        if (fencedMatch != null) {
            cleaned = fencedMatch.groupValues[1].trim()
        } else {
            cleaned = cleaned
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        }
        return cleaned
    }

    /** Lê `{"lines":[{"id","text"}]}` (ou array solto) e devolve só IDs esperados com texto não vazio. */
    internal fun parseTranslationById(
        raw: String,
        expectedIds: Set<Int>,
    ): Map<Int, String> {
        val cleaned = stripThinkingAndCodeFences(raw)
        val items =
            runCatching {
                val start = cleaned.indexOf('{')
                val end = cleaned.lastIndexOf('}')
                val arrayStart = cleaned.indexOf('[')
                if (start >= 0 && end > start && (arrayStart < 0 || start < arrayStart)) {
                    val obj = JSONObject(cleaned.substring(start, end + 1))
                    obj.optJSONArray("lines") ?: obj.optJSONArray("translations")
                } else {
                    extractJsonArray(cleaned)
                }
            }.getOrNull() ?: return emptyMap()
        val result = LinkedHashMap<Int, String>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (!item.has("id")) continue
            val id = item.optInt("id", Int.MIN_VALUE)
            if (id !in expectedIds) continue
            val text = item.optString("text").takeIf { it.isNotBlank() } ?: continue
            result[id] = text
        }
        return result
    }

    private const val MissingKeyMessage = "Chave da API OpenRouter não configurada"

    private val DefaultModelOption = AiModelOption(id = DefaultModel, displayName = "Automático (grátis)")

    private val RetryStrippedParameters = listOf("response_format", "reasoning")
    private val OptionalParameters = listOf("response_format", "temperature", "reasoning")
    private val THINK_BLOCK_REGEX = Regex("""<think\b[^>]*>.*?</think>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val CODE_FENCE_REGEX = Regex("""```(?:json)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    private val NonChatMarkers =
        listOf("whisper", "tts", "dall-e", "embed", "moderation", "rerank", "audio", "transcribe", "image", "guard")

    private fun apiException(
        status: Int,
        raw: String,
        detail: String? = null,
    ): AiServiceException {
        if (status == 429) return AiServiceException(RateLimitMessage, status = status)
        val message =
            detail?.takeIf { it.isNotBlank() }
                ?: runCatching { JSONObject(raw).readErrorMessage() }.getOrNull()
                ?: raw.take(240).ifBlank { "HTTP $status" }
        return AiServiceException("AI API failed ($status): $message", status = status)
    }
}
