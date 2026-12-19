package re.muwmix.yuma.flaccore.qbdlx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.flaccore.FlacLogger
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Outcome of a getFileUrl call, classified from the JSON body (spec §2). */
sealed interface QbdlxResolveResult {
    data class Ok(val url: String, val codec: String, val bitDepth: Int, val sampleRateHz: Int) : QbdlxResolveResult
    /** Token is dead/unauthenticated (preview/sample/fmt5). Caller marks it dead + rotates. */
    object TokenDead : QbdlxResolveResult
    /** Track unavailable for this token's region/rights. Caller tries other tokens. */
    object RegionLocked : QbdlxResolveResult
}

/** Thrown on an HTTP 401 (auth) — distinct so the source can markDead + rotate. */
class QbdlxAuthException(val status: Int, message: String? = null) : RuntimeException(message)
/**
 * Thrown on any other non-2xx / network failure — transient, do NOT mark dead.
 * [retryAfterMs] vem do cabeçalho `Retry-After` (429/503), já limitado; 0 = ausente.
 * [body] é o corpo completo da resposta: decisões (ex.: assinatura recusada) olham o corpo inteiro,
 * nunca a mensagem truncada usada no log.
 */
class QbdlxApiException(
    val status: Int,
    message: String? = null,
    val retryAfterMs: Long = 0L,
    internal val body: String = "",
) : RuntimeException(message)
/** O Qobuz recusou a assinatura do pedido: o App Secret não combina com o App ID. */
class QbdlxSignatureException(val appId: String, internal val secret: String) :
    RuntimeException("Qobuz recusou a assinatura (App Secret não combina com o App ID)") {
    override fun toString(): String = "QbdlxSignatureException(appId=$appId)"
}

class QbdlxApiClient(
    private val config: FlacConfig,
    sharedClient: OkHttpClient,
    private val signer: QbdlxSigner,
    private val signingResolver: QbdlxSigningResolver,
) {
    @Volatile
    internal var appId: String = ""
    internal var httpClient: OkHttpClient = sharedClient  // direct www.qobuz.com; no interceptor
    internal var baseUrl: String = ORIGIN
    internal var json: Json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val logger = FlacLogger(TAG)

    /** Search the Qobuz catalog. Throws [QbdlxAuthException] on 401, [QbdlxApiException] otherwise. */
    suspend fun search(query: String, token: String, limit: Int = 15): List<QbdlxTrack> =
        withContext(Dispatchers.IO) {
            appId = signingResolver.signingFor(token).appId.ifEmpty { config.qbdlxAppId().ifEmpty { appId } }
            val url = "$baseUrl/api.json/0.2/catalog/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("type", "tracks")
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("app_id", appId)
                .build()
            val body = get(url.toString(), token)
            runCatching { json.decodeFromString<QbdlxSearchResponse>(body).tracks.items }.getOrDefault(emptyList())
        }

    /** Resolve a track id to a signed FLAC URL, classified. */
    suspend fun getFileUrl(trackId: Long, formatId: Int, token: String): QbdlxResolveResult =
        withContext(Dispatchers.IO) {
            var attempts = 0
            var result: QbdlxResolveResult? = null
            while (result == null) {
                try {
                    result = getFileUrlOnce(trackId, formatId, token)
                } catch (e: QbdlxSignatureException) {
                    // Secret errado: tenta o próximo candidato, se houver; senão o erro sobe claro.
                    if (attempts++ < MAX_SECRET_ROTATIONS &&
                        signingResolver.rotateSecretAfterRejection(e.appId, e.secret)
                    ) {
                        logger.w("assinatura recusada pelo Qobuz; tentando o próximo App Secret")
                    } else {
                        throw e
                    }
                }
            }
            result
        }

    /**
     * Confere se App ID + App Secret assinam pedidos aceitos pelo Qobuz: busca uma faixa qualquer
     * do catálogo e pede a URL dela. true = assinatura aceita; false = recusada (secret errado).
     * Lança [QbdlxAuthException] se o token não for aceito.
     */
    suspend fun checkSigning(token: String): Boolean =
        withContext(Dispatchers.IO) {
            val track = search("Daft Punk Get Lucky", token, limit = 1).firstOrNull()
                ?: throw QbdlxApiException(0, "catálogo vazio")
            try {
                getFileUrl(track.id, 6, token)
                true
            } catch (e: QbdlxSignatureException) {
                false
            }
        }

    private suspend fun getFileUrlOnce(trackId: Long, formatId: Int, token: String): QbdlxResolveResult =
        withContext(Dispatchers.IO) {
            appId = signingResolver.signingFor(token).appId.ifEmpty { config.qbdlxAppId().ifEmpty { appId } }
            // Sign with THIS token's own (app_id, app_secret): the pool spans more
            // than one app_id and a connected account carries its own pair. Sign
            // with the wrong secret and Qobuz returns a 30-second preview, not FLAC.
            val signing = signingResolver.signingFor(token)
            // ts and sig MUST be one atomic read: take ts once, sign with it, send the same ts.
            val ts = signer.requestTs()
            val sig = signer.signGetFileUrl(ts = ts, trackId = trackId, formatId = formatId, appSecret = signing.appSecret)
            val url = "$baseUrl/api.json/0.2/track/getFileUrl".toHttpUrl().newBuilder()
                .addQueryParameter("track_id", trackId.toString())
                .addQueryParameter("format_id", formatId.toString())
                .addQueryParameter("app_id", signing.appId)
                .addQueryParameter("request_ts", ts.toString())
                .addQueryParameter("request_sig", sig)
                .addQueryParameter("intent", "stream")
                .build()
            val raw = try {
                get(url.toString(), token, appIdHeader = signing.appId)
            } catch (e: QbdlxApiException) {
                if (isSignatureRejection(e.status, e.body)) {
                    throw QbdlxSignatureException(signing.appId, signing.appSecret)
                }
                throw e
            }
            val file = json.decodeFromString<QbdlxFileUrl>(raw)
            val result = classify(file, formatId)
            if (result is QbdlxResolveResult.TokenDead) {
                // Sem a URL (ela carrega a assinatura do download): só o que explica a recusa.
                logger.w(
                    "getFileUrl classified TokenDead for track=$trackId fmt=$formatId; " +
                        "got fmt=${file.formatId} sample=${file.sample} restrictions=${file.restrictions.map { it.code }}",
                )
            }
            result
        }

    /**
     * Valida o token do próprio usuário: devolve nome, país e o que a assinatura permite
     * (lossless / hi-res), direto da resposta do Qobuz. Lança [QbdlxAuthException] se o token
     * não for aceito.
     */
    suspend fun account(token: String): QbdlxAccountInfo =
        withContext(Dispatchers.IO) {
            appId = signingResolver.signingFor(token).appId.ifEmpty { config.qbdlxAppId().ifEmpty { appId } }
            val url = "$baseUrl/api.json/0.2/user/get".toHttpUrl().newBuilder()
                .addQueryParameter("app_id", appId)
                .build()
            val user = json.decodeFromString<QbdlxUser>(get(url.toString(), token))
            val params = user.credential?.parameters
            QbdlxAccountInfo(
                name = user.displayName?.takeIf { it.isNotBlank() } ?: user.login.orEmpty(),
                country = user.countryCode,
                plan = params?.shortLabel ?: user.credential?.label,
                lossless = params?.losslessStreaming == true || params?.hiresStreaming == true,
                hiRes = params?.hiresStreaming == true,
            )
        }

    private fun classify(f: QbdlxFileUrl, requestedFormat: Int): QbdlxResolveResult {
        val unauthenticated = f.sample ||
            f.restrictions.any { it.code.equals("UserUnauthenticated", ignoreCase = true) }
        if (requestedFormat == MP3_320_FORMAT_ID) {
            // MP3 320 pedido de propósito: só vale o arquivo completo que o próprio Qobuz entrega
            // nesse formato (nunca uma prévia de 30 s, nunca algo convertido).
            if (unauthenticated) return QbdlxResolveResult.TokenDead
            if (f.url.isNullOrBlank() || f.formatId != MP3_320_FORMAT_ID) return QbdlxResolveResult.RegionLocked
            return QbdlxResolveResult.Ok(f.url, "mp3", 0, (f.samplingRate * 1000f).toInt())
        }
        // FLAC pedido e o Qobuz devolveu MP3 (fmt 5) = a conta/token não libera lossless.
        val dead = unauthenticated || f.formatId == MP3_320_FORMAT_ID
        if (dead) return QbdlxResolveResult.TokenDead
        if (f.url.isNullOrBlank() || f.formatId < 6) return QbdlxResolveResult.RegionLocked
        // formatId >= 6 here (5 already returned TokenDead) → always FLAC.
        return QbdlxResolveResult.Ok(f.url, "flac", f.bitDepth, (f.samplingRate * 1000f).toInt())
    }

    /**
     * Qobuz binds a `user_auth_token` to the app_id it was minted under: send a
     * different app's id and the SAME token answers 401. The pool mixes tokens from
     * two apps, so the id must come from the TOKEN, never from a client-wide
     * constant.
     *
     * Resolved here rather than at each endpoint because the endpoints that forgot
     * are exactly how this went unnoticed: [getFileUrl] was migrated to per-token
     * signing, the eight catalog calls were not, and since `search` runs first in
     * every resolve those tokens 401'd and were marked dead before signing was ever
     * reached. Measured on the live pool 2026-08-15: 2 of 18 tokens authenticated
     * with the primary app_id, 12 of 18 with their own — the pool was never "dead".
     */
    private suspend fun get(url: String, token: String, appIdHeader: String? = null): String {
        val tokenAppId = appIdHeader ?: signingResolver.signingFor(token).appId
        val req = Request.Builder().url(
            url.toHttpUrl().newBuilder().setQueryParameter("app_id", tokenAppId).build(),
        )
            .header("X-App-Id", tokenAppId)
            .header("X-User-Auth-Token", token)
            .header("Accept", "application/json")
            .header("User-Agent", UA)
            .get().build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                logger.w("auth 401 on ${url.substringBefore('?').substringAfterLast('/')}: ${body.take(160)}")
                throw QbdlxAuthException(401, body.take(120))
            }
            // A banned account is a DEAD TOKEN, not a service failure.
            //
            // Qobuz answers a blocked account with 403 USER_BLOCKED, which used to
            // fall through to the generic branch below: reported as a health
            // failure, never marked dead, never rotated away from. Because the
            // active token is sticky, one banned account in the pool meant every
            // single resolve failed to it and dropped to lossy YouTube — with the
            // other live tokens sitting unused. Observed on-device 2026-08-02.
            //
            // Matched on the error_code rather than the bare status so a 403 that
            // genuinely means "service said no" (rate limit, geo) still counts as
            // a transient failure and doesn't burn a good token.
            if (resp.code == 403 && body.contains("USER_BLOCKED", ignoreCase = true)) {
                logger.w("token's account is blocked (403 USER_BLOCKED) — marking dead + rotating")
                throw QbdlxAuthException(403, body.take(120))
            }
            if (!resp.isSuccessful) {
                logger.w("HTTP ${resp.code} on ${url.substringBefore('?').substringAfterLast('/')}: ${body.take(160)}")
                val retryAfterMs =
                    if (resp.code == 429 || resp.code == 503) parseRetryAfterMs(resp.header("Retry-After")) else 0L
                throw QbdlxApiException(resp.code, body.take(LOG_BODY_CHARS), retryAfterMs, body)
            }
            return body
        }
    }

    internal companion object {
        const val TAG = "QbdlxApiClient"
        /** Só para log/mensagem; a decisão de rotação lê o corpo completo. */
        const val LOG_BODY_CHARS = 1024
        /** Teto para o `Retry-After` do Qobuz: nunca segurar a fila por mais que isso de uma vez. */
        const val MAX_RETRY_AFTER_MS = 120_000L

        /** Qobuz recusou a assinatura do pedido (secret errado), olhando o corpo inteiro. */
        fun isSignatureRejection(status: Int, body: String): Boolean =
            status == 400 &&
                (body.contains("request_sig", ignoreCase = true) ||
                    body.contains("invalid signature", ignoreCase = true) ||
                    body.contains("invalid request signature", ignoreCase = true))

        /**
         * `Retry-After` em segundos ou HTTP-date (RFC 7231). Devolve ms limitados a
         * [MAX_RETRY_AFTER_MS]; 0 quando ausente ou inválido.
         */
        fun parseRetryAfterMs(header: String?, nowMs: Long = System.currentTimeMillis()): Long {
            val value = header?.trim().orEmpty()
            if (value.isEmpty()) return 0L
            value.toLongOrNull()?.let { secs -> return (secs * 1000L).coerceIn(0L, MAX_RETRY_AFTER_MS) }
            val dateMs = runCatching {
                java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli()
            }.getOrNull() ?: return 0L
            return (dateMs - nowMs).coerceIn(0L, MAX_RETRY_AFTER_MS)
        }

        const val MAX_SECRET_ROTATIONS = 8
        /** Qobuz format_id do MP3 320 kbps (6 = FLAC 16/44,1; 7 e 27 = Hi-Res). */
        const val MP3_320_FORMAT_ID = 5
        const val ORIGIN = "https://www.qobuz.com"
        const val UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Mobile Safari/537.36"
    }
}
