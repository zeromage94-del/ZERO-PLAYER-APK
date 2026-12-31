/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ai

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import re.muwmix.yuma.innertube.network.SharedHttpClient
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class AiServiceException(
    message: String,
    cause: Throwable? = null,
    val status: Int? = null,
) : Exception(message, cause) {
    /** Limite temporário da cota grátis: a chave continua válida. */
    val isRateLimit: Boolean
        get() = status == 429

    /** Cota, demora ou serviço fora do ar: passa sozinho, a chave continua válida. */
    val isTransient: Boolean
        get() = isRateLimit || status == 408 || (status != null && status >= 500)

    /** O serviço recusou a própria chave. */
    val isKeyRejected: Boolean
        get() = status == 401 || status == 403
}

/** Cliente de IA do Gemini e do OpenRouter, restrito aos modelos com uso gratuito (Chat Completions). */
object AiTextService {
    internal const val ChatEndpoint = "https://openrouter.ai/api/v1/chat/completions"
    internal const val ModelsEndpoint = "https://openrouter.ai/api/v1/models"

    /** O Gemini atende o mesmo formato Chat Completions do OpenRouter neste endereço. */
    internal const val GeminiChatEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    internal const val GeminiModelsEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai/models"
    private const val AppReferer = "https://github.com/zeromage94-del/ZERO-PLAYER-APK"
    private const val AppTitle = "Zero Player"

    /** Roteador gratuito do OpenRouter: escolhe um modelo grátis que esteja no ar. */
    internal const val DefaultModel = "openrouter/free"

    /**
     * Modelos grátis enxutos, em ordem de preferência. No automático vão antes do [DefaultModel], que
     * sorteia qualquer modelo do ar, inclusive os que raciocinam por muito tempo antes de responder.
     * O próprio OpenRouter passa para o seguinte quando um está lotado ou fora do ar.
     */
    internal val FastFreeModels =
        listOf(
            "google/gemma-4-26b-a4b-it:free",
            "nvidia/nemotron-3.5-lightning:free",
            "google/gemma-4-31b-it:free",
        )

    /** Modelos grátis maiores, que conhecem mais músicas. */
    internal val SmartFreeModels =
        listOf(
            "nvidia/nemotron-3.5-super-vl:free",
            "google/gemma-4-31b-it:free",
            "z-ai/glm-5.3:free",
        )

    /** Modelos do Gemini com cota gratuita. O Flash-Lite é o mais rápido. */
    internal const val GeminiFastModel = "gemini-3.5-flash-lite"
    internal const val GeminiFastBackupModel = "gemini-3.1-flash-lite"
    internal const val GeminiSmartModel = "gemini-helium"
    internal const val GeminiSmartBackupModel = "gemini-3.6-flash"

    /** Status em que vale tentar outro modelo: retirado do ar, lento, lotado ou com defeito. */
    private val FallbackStatuses = setOf(404, 408, 429, 500, 502, 503, 504)

    /**
     * Tempo total de uma tentativa. O readTimeout não basta: enquanto o modelo pensa, o OpenRouter
     * manda sinais de vida que o reiniciam, e a espera não acabava nunca.
     */
    private const val AttemptTimeoutMs = 25_000L

    /** Uma lista de músicas é uma resposta longa: modelo grátis bom ainda está escrevendo aos 25 segundos. */
    private const val SmartAttemptTimeoutMs = 45_000L

    /** Modelo lotado recusa na hora, mas o travado gasta a espera inteira: no segundo, desiste. */
    private const val MaxTimedOutAttempts = 2

    private const val BusyModelMs = 3 * 60_000L

    /**
     * No OpenRouter são só 50 pedidos por dia, e o concorrente gasta outro. Por isso ele só entra ao escolher
     * músicas: é raro, e os modelos maiores passam do limite de tempo com frequência.
     */
    internal fun hedgeDelayMs(
        provider: AiProvider,
        task: AiTask,
    ): Long? =
        when {
            provider == AiProvider.OPENROUTER -> if (task == AiTask.SMART) 12_000L else null
            task == AiTask.FAST -> 4_000L
            else -> 7_000L
        }

    /** Um lote de letra é curto: passou disso, o modelo travou e outro responde antes. */
    private const val TranslationAttemptTimeoutMs = 9_000L

    internal const val TimeoutMessage = "A IA gratuita demorou demais para responder. Tente de novo em instantes."

    private val client by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured =
                    SharedHttpClient.newBuilder()
                        .connectTimeout(20, TimeUnit.SECONDS)
                        .readTimeout(60, TimeUnit.SECONDS)
                        .writeTimeout(60, TimeUnit.SECONDS)
                        .callTimeout(0, TimeUnit.MILLISECONDS)
                        .retryOnConnectionFailure(true)
                        .build()
            }
        }
    }

    /** Chamada real à API: falha com [AiServiceException] se a chave/modelo não responderem. */
    suspend fun test(config: AiServiceConfig) {
        val response =
            complete(
                // Testa só o serviço principal: o reserva esconderia uma chave com problema.
                config = config.copy(backup = null),
                systemPrompt = "You are a health check endpoint. Reply with OK only.",
                userPrompt = "Reply exactly OK.",
                temperature = 0.0,
                // Muitos modelos grátis raciocinam antes de responder e gastam tokens com isso.
                maxTokens = 2048,
                task = AiTask.FAST,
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
                task = AiTask.FAST,
                attemptTimeoutMs = TranslationAttemptTimeoutMs,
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
        task: AiTask = AiTask.SMART,
        attemptTimeoutMs: Long = if (task == AiTask.SMART) SmartAttemptTimeoutMs else AttemptTimeoutMs,
    ): String {
        if (!config.canCallApi) throw AiServiceException(MissingKeyMessage)

        suspend fun ask(target: AiServiceConfig): String =
            withModelFallback(
                attempts = modelAttempts(target.provider, target.model, task),
                busy = busyModels,
                hedgeAfterMs = hedgeDelayMs(target.provider, task),
            ) { models ->
                val body =
                    buildChatCompletionBody(
                        model = models.first(),
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                        temperature = temperature,
                        maxTokens = maxTokens,
                        jsonMode = jsonMode,
                        provider = target.provider,
                        alternatives = models.drop(1),
                    )
                executeWithOptionalParamRetry(body) { payload ->
                    withinAttemptTime(attemptTimeoutMs) { requestChatCompletion(target, payload) }
                }
            }

        return try {
            ask(config)
        } catch (e: AiServiceException) {
            val backup = config.backup?.takeIf { it.canCallApi }
            if (backup == null || e.status !in FallbackStatuses) throw e
            ask(backup)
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
     * Tentativas em ordem. Cada uma traz o modelo pedido e, no OpenRouter, os que ele mesmo tenta em
     * seguida dentro do mesmo pedido (o que gasta uma só unidade da cota diária).
     */
    internal fun modelAttempts(
        provider: AiProvider,
        savedModel: String,
        task: AiTask,
    ): List<List<String>> =
        when (provider) {
            AiProvider.GEMINI -> {
                val chosen = savedModel.trim().takeIf { isGeminiModelId(it) }
                val automatic =
                    when (task) {
                        AiTask.FAST -> listOf(GeminiFastModel, GeminiFastBackupModel, GeminiSmartBackupModel)
                        AiTask.SMART -> listOf(GeminiSmartModel, GeminiSmartBackupModel, GeminiFastModel, GeminiFastBackupModel)
                    }
                (listOfNotNull(chosen) + automatic).distinct().map { listOf(it) }
            }

            AiProvider.OPENROUTER -> {
                val model = effectiveModel(savedModel)
                val first =
                    when {
                        model != DefaultModel -> listOf(model)
                        task == AiTask.FAST -> FastFreeModels
                        else -> SmartFreeModels
                    }
                // Os maiores travam mais: os enxutos, que respondem em segundos, ficam de reserva.
                val backup = FastFreeModels.takeIf { task == AiTask.SMART }
                listOfNotNull(first, backup, listOf(DefaultModel)).distinct()
            }
        }

    /**
     * Executa [block] com cada tentativa até uma responder; erro que não é do modelo interrompe na hora.
     * Com [hedgeAfterMs], quem passa desse tempo sem responder ganha um concorrente, e vale quem chegar primeiro.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal suspend fun <T> withModelFallback(
        attempts: List<List<String>>,
        busy: BusyModels = BusyModels(),
        hedgeAfterMs: Long? = null,
        block: suspend (models: List<String>) -> T,
    ): T =
        coroutineScope {
            val waiting = ArrayDeque(busy.lastInLine(attempts))
            val running = mutableSetOf<List<String>>()
            val answers = Channel<Pair<List<String>, Result<T>>>(Channel.UNLIMITED)
            var timedOut = 0

            fun startNext() {
                val models = waiting.removeFirst()
                running += models
                launch {
                    val answer =
                        try {
                            Result.success(block(models))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    answers.send(models to answer)
                }
            }

            startNext()
            while (true) {
                val arrived =
                    select<Pair<List<String>, Result<T>>?> {
                        answers.onReceive { it }
                        if (hedgeAfterMs != null && waiting.isNotEmpty()) onTimeout(hedgeAfterMs) { null }
                    }
                if (arrived == null) {
                    startNext()
                    continue
                }
                val (models, answer) = arrived
                running -= models
                val error = answer.exceptionOrNull()
                if (error == null) {
                    // Quem ainda não respondeu está lento: o próximo pedido começa por outro.
                    running.forEach(busy::mark)
                    coroutineContext.cancelChildren()
                    return@coroutineScope answer.getOrThrow()
                }
                if (error !is AiServiceException || error.status !in FallbackStatuses) throw error
                busy.mark(models)
                if (error.status == 408 && ++timedOut >= MaxTimedOutAttempts) waiting.clear()
                if (waiting.isNotEmpty()) {
                    startNext()
                } else if (running.isEmpty()) {
                    throw error
                }
            }
            error("Unreachable")
        }

    /** Lembra por alguns minutos quem recusou ou travou, para o próximo pedido começar por quem responde. */
    internal class BusyModels(
        private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    ) {
        private val busyUntil = ConcurrentHashMap<List<String>, Long>()

        fun mark(models: List<String>) {
            busyUntil[models] = nowMs() + BusyModelMs
        }

        fun lastInLine(attempts: List<List<String>>): List<List<String>> {
            val (busy, free) = attempts.partition { models -> busyUntil[models]?.let { nowMs() < it } == true }
            return free + busy
        }
    }

    private val busyModels = BusyModels()

    /** IDs do OpenRouter têm sempre `autor/modelo`; qualquer outra coisa é resto de provedor antigo. */
    internal fun effectiveModel(savedModel: String): String =
        savedModel.trim().takeIf { isOpenRouterModelId(it) } ?: DefaultModel

    internal fun isOpenRouterModelId(id: String): Boolean = id.indexOf('/') in 1 until id.length - 1

    internal fun isGeminiModelId(id: String): Boolean = id.startsWith("gemini-")

    /** O modelo salvo pode ser do outro serviço, escolhido antes de trocar a chave. */
    fun isModelOf(
        provider: AiProvider,
        id: String,
    ): Boolean =
        when (provider) {
            AiProvider.GEMINI -> isGeminiModelId(id)
            AiProvider.OPENROUTER -> isOpenRouterModelId(id)
        }

    suspend fun fetchModels(config: AiServiceConfig): List<AiModelOption> {
        if (!config.canCallApi) throw AiServiceException(MissingKeyMessage)
        return withinAttemptTime {
            val response =
                client.get(if (config.provider == AiProvider.GEMINI) GeminiModelsEndpoint else ModelsEndpoint) {
                    authHeaders(config)
                }
            val raw = response.bodyAsText()
            if (response.status.value !in 200..299) throw apiException(response.status.value, raw, provider = config.provider)
            if (config.provider == AiProvider.GEMINI) parseGeminiChatModels(raw) else parseFreeChatModels(raw)
        }
    }

    internal suspend fun <T> withinAttemptTime(
        timeoutMs: Long = AttemptTimeoutMs,
        request: suspend () -> T,
    ): T =
        try {
            withTimeoutOrNull(timeoutMs) { request() }
        } catch (e: SocketTimeoutException) {
            null
        } ?: throw AiServiceException(TimeoutMessage, status = 408)

    private suspend fun requestChatCompletion(
        config: AiServiceConfig,
        body: JSONObject,
    ): String {
        val response =
            client.post(if (config.provider == AiProvider.GEMINI) GeminiChatEndpoint else ChatEndpoint) {
                authHeaders(config)
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw, provider = config.provider)
        return parseChatContent(raw, config.provider)
    }

    private fun HttpRequestBuilder.authHeaders(config: AiServiceConfig) {
        header("Authorization", "Bearer ${config.apiKey.trim()}")
        if (config.provider != AiProvider.OPENROUTER) return
        header("HTTP-Referer", AppReferer)
        header("X-Title", AppTitle)
    }

    private fun parseJsonObjectOrThrow(
        raw: String,
        provider: AiProvider,
    ): JSONObject =
        try {
            JSONObject(raw)
        } catch (e: JSONException) {
            throw AiServiceException(
                "Resposta inválida recebida de ${provider.label} (esperado JSON; verifique conexão ou proxy).",
                cause = e,
                status = 502,
            )
        }

    /** O OpenRouter pode responder HTTP 200 com o erro do provedor dentro do corpo. */
    internal fun parseChatContent(
        raw: String,
        provider: AiProvider = AiProvider.OPENROUTER,
    ): String {
        val json = parseJsonObjectOrThrow(raw, provider)
        val choice = json.optJSONArray("choices")?.optJSONObject(0)
        val error = json.optJSONObject("error") ?: choice?.optJSONObject("error")
        if (error != null) throw apiException(error.optInt("code", 502), raw, error.optString("message"), provider)
        val message = choice?.optJSONObject("message")
        return message
            ?.takeUnless { it.isNull("content") }
            ?.optString("content")
            ?.takeIf { it.isNotBlank() }
            // 502: o modelo gastou a resposta raciocinando ou falhou; vale tentar outro.
            ?: throw AiServiceException("AI API returned an empty response", status = 502)
    }

    internal fun buildChatCompletionBody(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        jsonMode: Boolean = false,
        provider: AiProvider = AiProvider.OPENROUTER,
        alternatives: List<String> = emptyList(),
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
        when {
            provider == AiProvider.GEMINI ->
                body.put("reasoning_effort", if (model == GeminiFastModel || model == GeminiFastBackupModel) "minimal" else "low")

            // Estes aceitam responder sem raciocinar; pedir esforço "low" ligaria o raciocínio neles.
            model in FastFreeModels -> body.put("reasoning", JSONObject().put("enabled", false))
            else -> body.put("reasoning", JSONObject().put("effort", "low"))
        }
        if (alternatives.isNotEmpty()) body.put("models", JSONArray(listOf(model) + alternatives))
        if (jsonMode) body.put("response_format", JSONObject().put("type", "json_object"))
        return body
    }

    /** Só modelos de chat com custo zero, com o roteador [DefaultModel] sempre no topo. */
    internal fun parseFreeChatModels(raw: String): List<AiModelOption> {
        val data = parseJsonObjectOrThrow(raw, AiProvider.OPENROUTER).optJSONArray("data") ?: return listOf(DefaultModelOption)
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

    /** Só os modelos de texto do Gemini com cota gratuita; os maiores (Pro, Carbon) são cobrados. */
    internal fun parseGeminiChatModels(raw: String): List<AiModelOption> {
        val data = parseJsonObjectOrThrow(raw, AiProvider.GEMINI).optJSONArray("data") ?: JSONArray()
        val ids =
            List(data.length()) { data.optJSONObject(it)?.optString("id").orEmpty().removePrefix("models/") }
                .filter { id ->
                    isGeminiModelId(id) &&
                        (id.contains("flash") || id == GeminiSmartModel) &&
                        GeminiNonChatMarkers.none { id.contains(it) }
                }
        return listOf(AiModelOption(id = "", displayName = "Automático (recomendado)")) +
            ids.distinct().sortedDescending().map { AiModelOption(id = it, displayName = it) }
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

    private const val MissingKeyMessage = "Chave da API de IA não configurada"

    private val DefaultModelOption = AiModelOption(id = DefaultModel, displayName = "Automático (grátis)")

    private val RetryStrippedParameters = listOf("response_format", "reasoning", "reasoning_effort")
    private val OptionalParameters = listOf("response_format", "temperature", "reasoning", "reasoning_effort")
    private val THINK_BLOCK_REGEX = Regex("""<think\b[^>]*>.*?</think>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val CODE_FENCE_REGEX = Regex("""```(?:json)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    private val NonChatMarkers =
        listOf("whisper", "tts", "dall-e", "embed", "moderation", "rerank", "audio", "transcribe", "image", "guard")

    private val GeminiNonChatMarkers =
        NonChatMarkers + listOf("live", "omni", "native", "computer", "robotics", "preview")

    internal fun apiException(
        status: Int,
        raw: String,
        detail: String? = null,
        provider: AiProvider = AiProvider.OPENROUTER,
    ): AiServiceException {
        if (status == 429) {
            return AiServiceException(
                "Limite de uso gratuito do ${provider.label} atingido. Aguarde alguns minutos e tente de novo.",
                status = status,
            )
        }
        if (status == 503) {
            return AiServiceException(
                "O ${provider.label} está lotado agora. Tente de novo em instantes.",
                status = status,
            )
        }
        val message =
            detail?.takeIf { it.isNotBlank() }
                ?: runCatching { firstJsonObject(raw).readErrorMessage() }.getOrNull()
                ?: raw.take(240).ifBlank { "HTTP $status" }
        // O Gemini recusa chave inválida com HTTP 400, e não 401 como o OpenRouter.
        val isGeminiKeyError = provider == AiProvider.GEMINI && status == 400 && message.contains("API key", ignoreCase = true)
        val resolvedStatus = if (isGeminiKeyError) 401 else status
        if (resolvedStatus == 401) {
            return AiServiceException(
                "O ${provider.label} recusou a chave da API. Confira a chave em Integração de IA.",
                status = resolvedStatus,
            )
        }
        return AiServiceException("AI API failed ($resolvedStatus): $message", status = resolvedStatus)
    }

    /** O Gemini às vezes devolve o erro dentro de uma lista. */
    private fun firstJsonObject(raw: String): JSONObject {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("[")) JSONArray(trimmed).getJSONObject(0) else JSONObject(trimmed)
    }
}
