package moe.rukamori.archivetune.library

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Cliente HTTP leve para sincronização direta via Wi-Fi local (LAN) com o Zero Music PC.
 * Usa o formato aberto ZeroMusicSync v1 (sem tokens de streaming ou credenciais).
 */
object LanSyncClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun normalizeLanSyncUrl(rawInput: String, optionalToken: String = ""): String {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "Informe o endereço exibido pelo Zero Music PC." }
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val uri = URI(withScheme)
        val host = uri.host?.trim().orEmpty()
        require(host.isNotEmpty()) { "Endereço de rede inválido." }
        val basePath = if (uri.path.isNullOrBlank() || uri.path == "/") "/sync" else uri.path
        val cleanToken = optionalToken.trim()
        val query = when {
            !uri.query.isNullOrBlank() -> uri.query
            cleanToken.isNotEmpty() -> "token=$cleanToken"
            else -> null
        }
        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        val queryPart = if (query != null) "?$query" else ""
        return "${uri.scheme.lowercase()}://$host$portPart$basePath$queryPart"
    }

    fun pullFromPc(rawUrl: String, optionalToken: String = ""): Result<PortableSyncBundle> = runCatching {
        val url = normalizeLanSyncUrl(rawUrl, optionalToken)
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${body.take(180)}")
            }
            LibrarySyncPort.parseImportJson(body)
        }
    }

    fun pushToPc(
        rawUrl: String,
        favorites: List<PortableSyncTrack>,
        playlists: List<PortableSyncPlaylist> = emptyList(),
        optionalToken: String = "",
    ): Result<String> = runCatching {
        val url = normalizeLanSyncUrl(rawUrl, optionalToken)
        val payload = LibrarySyncPort.exportJson(favorites = favorites, playlists = playlists)
        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${body.take(180)}")
            }
            body
        }
    }
}
