package moe.rukamori.archivetune.utils

import java.net.URI
import java.util.Locale

/**
 * Reconhece links do Spotify que o app abre sozinho (playlist e álbum) e devolve a rota da tela
 * correspondente. Aceita `https://open.spotify.com/playlist/ID`, com `/intl-pt/` no caminho, com
 * `?si=...`, e o formato `spotify:playlist:ID`. Kotlin puro para ser testado sem Android.
 */
object SpotifyLinks {
    enum class Kind { PLAYLIST, ALBUM }

    data class Found(val kind: Kind, val id: String) {
        val route: String get() = when (kind) {
            Kind.PLAYLIST -> "spotify_playlist/$id"
            Kind.ALBUM -> "spotify_album/$id"
        }
    }

    private val ID = Regex("^[A-Za-z0-9]{10,40}$")
    private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val URI_RE = Regex("""spotify:(playlist|album):([A-Za-z0-9]{10,40})""", RegexOption.IGNORE_CASE)
    private val HOSTS = setOf("open.spotify.com", "play.spotify.com")
    private const val MAX_TEXT = 4000

    fun find(text: String?): Found? {
        if (text.isNullOrBlank() || text.length > MAX_TEXT) return null
        URI_RE.find(text)?.let { m ->
            return Found(if (m.groupValues[1].equals("album", true)) Kind.ALBUM else Kind.PLAYLIST, m.groupValues[2])
        }
        for (match in URL_RE.findAll(text)) {
            parseUrl(match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}'))?.let { return it }
        }
        return null
    }

    fun parseUrl(url: String): Found? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.US) ?: return null
        if (host !in HOSTS) return null
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
            .dropWhile { it.startsWith("intl-", ignoreCase = true) || it.equals("embed", ignoreCase = true) }
        if (segments.size < 2) return null
        val kind = when (segments[0].lowercase(Locale.US)) {
            "playlist" -> Kind.PLAYLIST
            "album" -> Kind.ALBUM
            else -> return null
        }
        val id = segments[1]
        return if (ID.matches(id)) Found(kind, id) else null
    }
}
