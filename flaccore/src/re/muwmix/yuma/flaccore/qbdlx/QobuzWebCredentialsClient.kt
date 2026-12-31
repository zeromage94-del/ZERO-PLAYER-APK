package re.muwmix.yuma.flaccore.qbdlx

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.flaccore.FlacLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64

/** Fonte das credenciais públicas do player web (testes injetam uma fixa). */
fun interface QobuzWebCredentials {
    suspend fun fetch(): QobuzWebCreds?
}

data class QobuzWebCreds(
    val appId: String,
    val appSecrets: List<String>,
) {
    val normalizedSecrets: String
        get() = QobuzSecrets.normalize(appSecrets.joinToString(","))
}

/**
 * Busca opcional das credenciais públicas (`app_id` e `app_secret`) expostas pelo player web
 * oficial do Qobuz (`play.qobuz.com/login` primeiro, com fallback para `open.qobuz.com`).
 *
 * O Qobuz vincula o `user_auth_token` ao `app_id` em que ele foi gerado: tokens obtidos no player
 * web (`play.qobuz.com`) falham com HTTP 401 se enviados com o `app_id` de `open.qobuz.com`.
 * Por isso `play.qobuz.com` tem prioridade.
 *
 * Não substitui nem altera o `user_auth_token` pessoal do usuário e nunca registra secrets em log.
 */
class QobuzWebCredentialsClient(
    private val client: OkHttpClient,
    internal var openOrigin: String = OPEN_ORIGIN,
    internal var playOrigin: String = PLAY_ORIGIN,
) : QobuzWebCredentials {
    private val logger = FlacLogger(TAG)

    override suspend fun fetch(): QobuzWebCreds? =
        withContext(Dispatchers.IO) {
            try {
                fetchFromPlayQobuz() ?: fetchFromOpenQobuz()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.w("fetch error: ${e::class.simpleName}")
                null
            }
        }

    /**
     * Devolve todas as credenciais web disponíveis em ordem de prioridade (`play.qobuz.com`,
     * depois `open.qobuz.com`), sem repetir `appId`.
     */
    suspend fun fetchCandidates(): List<QobuzWebCreds> =
        withContext(Dispatchers.IO) {
            val out = LinkedHashMap<String, QobuzWebCreds>()
            try {
                fetchFromPlayQobuz()?.let { out[it.appId] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            try {
                fetchFromOpenQobuz()?.let { out.putIfAbsent(it.appId, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            out.values.toList()
        }

    private fun fetchFromOpenQobuz(): QobuzWebCreds? {
        val html = getText("$openOrigin/", "open_index") ?: return null
        val chunks = OPEN_CHUNK_REGEX.findAll(html).map { it.value }.distinct().toList()
        for (chunkPath in chunks) {
            val js = getText("$openOrigin$chunkPath", "open_chunk") ?: continue
            extractOpenQobuzCreds(js)?.let { creds ->
                logger.i("open fetch ok: chunks=${chunks.size} appIdLen=${creds.appId.length} secrets=${creds.appSecrets.size}")
                return creds
            }
        }
        return null
    }

    private fun fetchFromPlayQobuz(): QobuzWebCreds? {
        val html = getText("$playOrigin/login", "play_login") ?: return null
        val bundlePath = PLAY_BUNDLE_REGEX.find(html)?.groupValues?.get(1) ?: return null
        val js = getText("$playOrigin$bundlePath", "play_bundle") ?: return null
        return extractPlayBundleCreds(js)?.also { creds ->
            logger.i("play fetch ok: appIdLen=${creds.appId.length} secrets=${creds.appSecrets.size}")
        }
    }

    private fun getText(url: String, label: String): String? {
        val req =
            Request
                .Builder()
                .url(url)
                .header("User-Agent", UA)
                .get()
                .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    logger.w("$label HTTP ${resp.code}")
                    null
                } else {
                    resp.body.string()
                }
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "QobuzWebCreds"
        private const val OPEN_ORIGIN = "https://open.qobuz.com"
        private const val PLAY_ORIGIN = "https://play.qobuz.com"
        private const val UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

        private val OPEN_CHUNK_REGEX = Regex("""/resources/[^"']+\.js""")
        private val OPEN_CREDS_REGEX =
            Regex("""app_id\s*:\s*["'](\d{6,12})["']\s*,\s*app_secret\s*:\s*["']([a-fA-F0-9]{32})["']""")

        private val PLAY_BUNDLE_REGEX = Regex("""<script[^>]+src="(/resources/[^"]+bundle\.js)"""")
        private val PLAY_APP_ID_REGEX = Regex("""production:\{api:\{appId:"(\d{6,12})"""")
        private val PLAY_SEED_REGEX =
            Regex("""initialSeed\("([\w=+/]+)",window\.utimezone\.([a-z]+)\)""")
        private val PLAY_INFO_EXTRAS_REGEX =
            Regex("""name:"\w+/([A-Za-z]+)",info:"([\w=+/]+)",extras:"([\w=+/]+)"""")
        private val HEX_SECRET_REGEX = Regex("""^[a-fA-F0-9]{32}$""")

        internal fun extractOpenQobuzCreds(js: String): QobuzWebCreds? {
            val match = OPEN_CREDS_REGEX.find(js) ?: return null
            val appId = match.groupValues[1]
            val secret = match.groupValues[2].lowercase()
            return QobuzWebCreds(appId = appId, appSecrets = listOf(secret))
        }

        internal fun extractPlayBundleCreds(js: String): QobuzWebCreds? {
            val appId = PLAY_APP_ID_REGEX.find(js)?.groupValues?.get(1) ?: return null
            val seedsByTz = linkedMapOf<String, String>()
            PLAY_SEED_REGEX.findAll(js).forEach { m ->
                val seed = m.groupValues[1]
                val tz = m.groupValues[2].lowercase()
                if (tz !in seedsByTz) seedsByTz[tz] = seed
            }
            if (seedsByTz.isEmpty()) return null

            val secrets = linkedSetOf<String>()
            PLAY_INFO_EXTRAS_REGEX.findAll(js).forEach { m ->
                val tz = m.groupValues[1].lowercase()
                val seed = seedsByTz[tz] ?: return@forEach
                val combined = seed + m.groupValues[2] + m.groupValues[3]
                if (combined.length <= 44) return@forEach
                val trimmed = combined.dropLast(44)
                val decoded =
                    runCatching {
                        String(Base64.getDecoder().decode(trimmed), Charsets.UTF_8).trim()
                    }.getOrNull() ?: return@forEach
                if (HEX_SECRET_REGEX.matches(decoded)) {
                    secrets += decoded.lowercase()
                }
            }
            if (secrets.isEmpty()) return null
            return QobuzWebCreds(appId = appId, appSecrets = secrets.toList())
        }
    }
}
