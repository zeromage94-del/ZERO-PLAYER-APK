package re.muwmix.yuma.utils

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * Políticas centralizadas de validação de fronteira de confiança (WebViews de login,
 * rotas externas via Intent, URLs de atualização de APK e hosts da rede local).
 */
object AppSecurityPolicies {
    private val GOOGLE_YOUTUBE_AUTH_ROOTS =
        setOf(
            "youtube.com",
            "google.com",
            "googleapis.com",
            "gstatic.com",
        )

    private val YOUTUBE_COOKIE_ROOTS =
        setOf(
            "youtube.com",
        )

    private val TRUSTED_GITHUB_RELEASE_CDN_HOSTS =
        setOf(
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com",
        )

    private val SAFE_ROUTE_ID_REGEX = Regex("^[A-Za-z0-9._:@-]+$")

    private fun hostMatchesRoot(
        host: String,
        root: String,
    ): Boolean = host == root || host.endsWith(".$root")

    private fun parseHttpsUri(rawUrl: String?): URI? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.userInfo.isNullOrEmpty()) return null
        val host = uri.host?.trim()?.lowercase(Locale.US).orEmpty()
        if (host.isEmpty()) return null
        return uri
    }

    /** URL HTTPS confiável para o fluxo de login do Google/YouTube (sem redirecionamento arbitrário). */
    fun isTrustedGoogleYouTubeAuthUrl(rawUrl: String?): Boolean {
        val uri = parseHttpsUri(rawUrl) ?: return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return GOOGLE_YOUTUBE_AUTH_ROOTS.any { hostMatchesRoot(host, it) }
    }

    /** Origem HTTPS do YouTube autorizada a invocar `@JavascriptInterface` e capturar sessão. */
    fun isTrustedYouTubeOrigin(rawUrl: String?): Boolean {
        val uri = parseHttpsUri(rawUrl) ?: return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return YOUTUBE_COOKIE_ROOTS.any { hostMatchesRoot(host, it) }
    }

    /** Sanitiza URL inicial do WebView de login; cai no padrão se não for domínio confiável HTTPS. */
    fun sanitizeGoogleLoginStartUrl(
        rawUrl: String?,
        defaultUrl: String,
    ): String {
        val trimmed = rawUrl?.trim()
        return if (isTrustedGoogleYouTubeAuthUrl(trimmed)) trimmed!! else defaultUrl
    }

    /** Apenas HTTPS (ou `about:blank`) pode ser carregado nos WebViews de autenticação. */
    fun isSafeHttpsWebViewUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.equals("about:blank", ignoreCase = true)) return true
        return parseHttpsUri(trimmed) != null
    }

    /**
     * Valida o extra `"navigate_to"` recebido por `MainActivity` (activity exportada).
     * Aceita apenas rotas internas legítimas (notificação de update, recuperação de login confiável
     * e destinos de download), bloqueando `autostart=1`, URLs arbitrárias ou rotas inválidas.
     */
    fun isAllowedExternalNavigateToRoute(rawRoute: String?): Boolean {
        val route = rawRoute?.trim().orEmpty()
        if (route.isEmpty() || route.length > 512) return false
        if (route.any { it.isISOControl() }) return false

        val path = route.substringBefore('?')
        val query = route.substringAfter('?', "")

        return when {
            path == "settings/update" -> query.isEmpty()

            path == "auto_playlist/downloaded" ->
                query.isEmpty() || query == "tab=progress" || query == "tab=downloaded"

            path == "login" -> {
                if (query.isEmpty()) {
                    true
                } else {
                    val params =
                        query
                            .split('&')
                            .mapNotNull { part ->
                                val idx = part.indexOf('=')
                                if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
                            }.toMap()
                    if (params.keys != setOf("url")) {
                        false
                    } else {
                        val decodedUrl = runCatching { URLDecoder.decode(params["url"].orEmpty(), "UTF-8") }.getOrNull()
                        isTrustedGoogleYouTubeAuthUrl(decodedUrl)
                    }
                }
            }

            path.startsWith("spotify_playlist/") -> {
                val id = path.removePrefix("spotify_playlist/")
                query.isEmpty() && id.isNotEmpty() && SAFE_ROUTE_ID_REGEX.matches(id)
            }

            path.startsWith("spotify_album/") -> {
                val id = path.removePrefix("spotify_album/")
                query.isEmpty() && id.isNotEmpty() && SAFE_ROUTE_ID_REGEX.matches(id)
            }

            else -> false
        }
    }

    /**
     * Aceita apenas downloads HTTPS provenientes do repositório oficial no GitHub ou de seus
     * CDNs de release (`objects.githubusercontent.com` / `release-assets.githubusercontent.com`).
     */
    fun isTrustedGitHubUpdateUrl(
        rawUrl: String?,
        repoPath: String,
    ): Boolean {
        val uri = parseHttpsUri(rawUrl) ?: return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        val rawPath = uri.rawPath.orEmpty()
        val lowerRawPath = rawPath.lowercase(Locale.US)
        // Rejeita path traversal bruto ou percent-encoded (.., %2e, %5c) antes e depois da normalização.
        if (lowerRawPath.contains("..") || lowerRawPath.contains("%2e") || lowerRawPath.contains("%5c")) {
            return false
        }
        val normalizedPath = uri.normalize().rawPath.orEmpty().lowercase(Locale.US)
        if (normalizedPath.contains("..")) return false
        if (host == "github.com") {
            val normalizedRepo = repoPath.trim('/').lowercase(Locale.US)
            return normalizedPath.startsWith("/$normalizedRepo/releases/")
        }
        return host in TRUSTED_GITHUB_RELEASE_CDN_HOSTS
    }

    /**
     * Diz se o host fica no escopo privado local (RFC1918, loopback, CGNAT/Tailscale,
     * IPv6 ULA ou `.local` mDNS). Hosts públicos e link-local metadata (`169.254.x.x`) ficam de fora.
     */
    fun isAllowedLanSyncHost(rawHost: String?): Boolean {
        val host =
            rawHost
                ?.trim()
                ?.removePrefix("[")
                ?.removeSuffix("]")
                ?.lowercase(Locale.US)
                .orEmpty()
        if (host.isEmpty()) return false
        if (host == "localhost") return true
        if (host.endsWith(".local") && host.length > ".local".length && !host.contains("..")) return true

        val isNumericLiteral =
            host.all { it.isDigit() || it == '.' } ||
                (host.contains(':') && host.all { it.isDigit() || it in 'a'..'f' || it == ':' })
        if (!isNumericLiteral) return false

        val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        return when (addr) {
            is Inet4Address -> isAllowedLanIpv4(addr.address)
            is Inet6Address -> isAllowedLanIpv6(addr)
            else -> false
        }
    }

    private fun isAllowedLanIpv4(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        // Bloqueia explicitamente 169.254.0.0/16 (link-local / cloud metadata) e 0.0.0.0/8
        if (b0 == 169 && b1 == 254) return false
        if (b0 == 0) return false
        return when {
            b0 == 127 -> true // loopback 127.0.0.0/8
            b0 == 10 -> true // RFC1918 10.0.0.0/8
            b0 == 172 && b1 in 16..31 -> true // RFC1918 172.16.0.0/12
            b0 == 192 && b1 == 168 -> true // RFC1918 192.168.0.0/16
            b0 == 100 && b1 in 64..127 -> true // RFC6598 100.64.0.0/10 (Tailscale / CGNAT)
            else -> false
        }
    }

    private fun isAllowedLanIpv6(addr: Inet6Address): Boolean {
        if (addr.isLoopbackAddress) return true
        if (addr.isLinkLocalAddress || addr.isAnyLocalAddress || addr.isMulticastAddress) return false
        val bytes = addr.address
        if (bytes.size != 16) return false
        val first = bytes[0].toInt() and 0xFF
        // Unique Local Addresses (fc00::/7)
        return (first and 0xFE) == 0xFC
    }
}
