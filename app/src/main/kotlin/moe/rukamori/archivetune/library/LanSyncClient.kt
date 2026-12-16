package moe.rukamori.archivetune.library

import moe.rukamori.archivetune.utils.AppSecurityPolicies
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

data class DiscoveredPcPeer(
    val url: String,
    val token: String,
    val deviceName: String,
)

/**
 * Cliente HTTP leve para sincronização direta via Wi-Fi local (LAN) com o Zero Music PC.
 * Usa o formato aberto ZeroMusicSync v1 (sem tokens de streaming ou credenciais).
 */
object LanSyncClient {
    const val DISCOVERY_UDP_PORT = 47821
    private const val MAX_SYNC_RESPONSE_BYTES = 16 * 1024 * 1024 // 16 MB
    private val discoveryProbeBytes = "ZERO_SYNC_DISCOVER".toByteArray(Charsets.UTF_8)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    internal val client: OkHttpClient by lazy {
        moe.rukamori.archivetune.innertube.network.SharedHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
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
        val scheme = uri.scheme?.lowercase().orEmpty()
        require(scheme == "http" || scheme == "https") { "Esquema de rede inválido." }
        require(uri.userInfo.isNullOrEmpty()) { "Endereço de rede inválido." }
        val host = uri.host?.trim().orEmpty()
        require(host.isNotEmpty()) { "Endereço de rede inválido." }
        require(AppSecurityPolicies.isAllowedLanSyncHost(host)) {
            "A sincronização LAN só aceita endereços privados da rede local."
        }
        val basePath = if (uri.path.isNullOrBlank() || uri.path == "/") "/sync" else uri.path
        val cleanToken = optionalToken.trim()
        val query = when {
            !uri.query.isNullOrBlank() -> uri.query
            cleanToken.isNotEmpty() -> "token=$cleanToken"
            else -> null
        }
        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        val queryPart = if (query != null) "?$query" else ""
        return "$scheme://$host$portPart$basePath$queryPart"
    }

    fun discoverPcOnLan(
        timeoutMs: Int = 2500,
        port: Int = DISCOVERY_UDP_PORT,
        targetHost: String = "255.255.255.255",
    ): Result<DiscoveredPcPeer> = runCatching {
        DatagramSocket().use { sock ->
            sock.broadcast = true
            sock.soTimeout = timeoutMs
            val addr = InetAddress.getByName(targetHost)
            val probe = DatagramPacket(discoveryProbeBytes, discoveryProbeBytes.size, addr, port)
            sock.send(probe)
            val buf = ByteArray(1024)
            val resp = DatagramPacket(buf, buf.size)
            sock.receive(resp)
            val raw = String(resp.data, 0, resp.length, Charsets.UTF_8)
            val obj = JSONObject(raw)
            require(obj.optString("app") == "ZeroMusicSync") { "Resposta inválida na rede local." }
            val rawUrl = obj.optString("url").trim()
            require(rawUrl.isNotEmpty()) { "Endereço do PC ausente na resposta." }
            val token = obj.optString("token").trim()
            // Valida estritamente que a URL anunciada via UDP aponta para um host privado LAN.
            val validatedUrl = normalizeLanSyncUrl(rawUrl, token)
            DiscoveredPcPeer(
                url = validatedUrl,
                token = token,
                deviceName = obj.optString("deviceName").trim().ifBlank { "Zero Music PC" },
            )
        }
    }

    private fun readBoundedBody(body: ResponseBody?): String {
        val stream = body?.byteStream() ?: return ""
        val declared = body.contentLength()
        if (declared > MAX_SYNC_RESPONSE_BYTES) {
            throw IOException("Resposta de sincronização LAN excede o limite de segurança.")
        }
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        stream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_SYNC_RESPONSE_BYTES) {
                    throw IOException("Resposta de sincronização LAN excede o limite de segurança.")
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun pullFromPc(rawUrl: String, optionalToken: String = ""): Result<PortableSyncBundle> = runCatching {
        val url = normalizeLanSyncUrl(rawUrl, optionalToken)
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = readBoundedBody(resp.body)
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
            val body = readBoundedBody(resp.body)
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${body.take(180)}")
            }
            body
        }
    }
}
