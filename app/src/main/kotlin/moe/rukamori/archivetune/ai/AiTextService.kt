/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

class AiServiceException(
    message: String,
    cause: Throwable? = null,
    val status: Int? = null,
) : Exception(message, cause)

/** Cliente de IA exclusivo da OpenAI (Chat Completions). */
object AiTextService {
    private const val OpenAiEndpoint = "https://api.openai.com/v1/chat/completions"
    private const val OpenAiModelsEndpoint = "https://api.openai.com/v1/models"
    internal const val DefaultModel = "gpt-4o"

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
        val model = config.model.ifBlank { DefaultModel }
        val response =
            complete(
                config = config.copy(model = model),
                systemPrompt = "You are a health check endpoint. Reply with OK only.",
                userPrompt = "Reply exactly OK.",
                temperature = 0.0,
                // Modelos de raciocínio consomem tokens internos antes de responder.
                maxTokens = if (isReasoningModel(model)) 2048 else 256,
            ).trim()
        val cleaned = response.trim().trimEnd('.', '!', ' ')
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
        if (!config.canCallApi) throw AiServiceException("OpenAI API key is not configured")
        val model = config.model.ifBlank { DefaultModel }
        val body =
            buildChatCompletionBody(
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
                jsonMode = jsonMode,
            )
        return try {
            postChatCompletion(config.apiKey, body)
        } catch (e: AiServiceException) {
            // Alguns modelos novos recusam "temperature": tenta uma vez sem o parâmetro.
            if (body.has("temperature") && e.status == 400 && e.message.orEmpty().contains("temperature", ignoreCase = true)) {
                body.remove("temperature")
                postChatCompletion(config.apiKey, body)
            } else {
                throw e
            }
        }
    }

    suspend fun fetchModels(config: AiServiceConfig): List<AiModelOption> {
        if (!config.canCallApi) throw AiServiceException("OpenAI API key is not configured")
        val response =
            client.get(OpenAiModelsEndpoint) {
                header("Authorization", "Bearer ${config.apiKey.trim()}")
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
        return parseChatModels(raw)
    }

    private suspend fun postChatCompletion(
        apiKey: String,
        body: JSONObject,
    ): String {
        val response =
            client.post(OpenAiEndpoint) {
                header("Authorization", "Bearer ${apiKey.trim()}")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
        val content =
            JSONObject(raw)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.takeIf { it.isNotBlank() }
        return content ?: throw AiServiceException("AI API returned an empty response")
    }

    /** Modelos de raciocínio (o1/o3/o4/gpt-5*) não aceitam `temperature` nem `max_tokens`. */
    internal fun isReasoningModel(model: String): Boolean {
        val id = model.trim().lowercase(Locale.ROOT).substringAfterLast('/')
        return ReasoningPrefixes.any { prefix -> id == prefix || id.startsWith("$prefix-") || id.startsWith("$prefix.") }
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
                .put("max_completion_tokens", maxTokens)
        if (!isReasoningModel(model)) body.put("temperature", temperature)
        if (jsonMode) body.put("response_format", JSONObject().put("type", "json_object"))
        return body
    }

    /** `/v1/models` devolve também áudio, imagem, embeddings etc.; só modelos de chat servem aqui. */
    internal fun isChatModel(id: String): Boolean {
        val normalized = id.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        if (NonChatMarkers.any { normalized.contains(it) }) return false
        return normalized.startsWith("gpt-") ||
            normalized.startsWith("chatgpt-") ||
            normalized.startsWith("ft:gpt-") ||
            isReasoningModel(normalized)
    }

    internal fun parseChatModels(raw: String): List<AiModelOption> {
        val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val id = data.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() } ?: continue
                if (isChatModel(id)) add(AiModelOption(id = id, displayName = id))
            }
        }.distinctBy { it.id }.sortedBy { it.id }
    }

    /** Lê `{"lines":[{"id","text"}]}` (ou array solto) e devolve só IDs esperados com texto não vazio. */
    internal fun parseTranslationById(
        raw: String,
        expectedIds: Set<Int>,
    ): Map<Int, String> {
        val cleaned =
            raw
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        val items =
            runCatching {
                val start = cleaned.indexOf('{')
                val arrayStart = cleaned.indexOf('[')
                if (start >= 0 && (arrayStart < 0 || start < arrayStart)) {
                    val obj = JSONObject(cleaned.substring(start, cleaned.lastIndexOf('}') + 1))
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

    private val ReasoningPrefixes = listOf("o1", "o3", "o4", "gpt-5")

    private val NonChatMarkers =
        listOf(
            "whisper",
            "tts",
            "dall-e",
            "embedding",
            "moderation",
            "babbage",
            "davinci",
            "sora",
            "realtime",
            "audio",
            "transcribe",
            "image",
            "instruct",
        )

    private fun apiException(
        status: Int,
        raw: String,
    ): AiServiceException {
        val message =
            runCatching { JSONObject(raw).readErrorMessage() }.getOrNull()
                ?: raw.take(240).ifBlank { "HTTP $status" }
        return AiServiceException("AI API failed ($status): $message", status = status)
    }
}
