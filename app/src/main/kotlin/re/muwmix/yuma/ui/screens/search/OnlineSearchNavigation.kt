/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import android.util.Base64
import re.muwmix.yuma.utils.SpotifyLinks

internal const val OnlineSearchResultRoute = "search/{encodedQuery}"
internal const val OnlineSearchResultRoutePrefix = "search/"
internal const val OnlineSearchResultArgument = "encodedQuery"

private const val EmptyOnlineSearchQuery = "~"
private val OnlineSearchQueryEncodingFlags =
    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

internal fun onlineSearchResultRoute(query: String): String {
    val encodedQuery =
        if (query.isEmpty()) {
            EmptyOnlineSearchQuery
        } else {
            Base64.encodeToString(
                query.toByteArray(Charsets.UTF_8),
                OnlineSearchQueryEncodingFlags,
            )
        }

    return "$OnlineSearchResultRoutePrefix$encodedQuery"
}

internal fun decodeOnlineSearchQuery(encodedQuery: String): String =
    if (encodedQuery == EmptyOnlineSearchQuery) {
        ""
    } else {
        runCatching {
            String(
                Base64.decode(encodedQuery, OnlineSearchQueryEncodingFlags),
                Charsets.UTF_8,
            )
        }.getOrElse {
            encodedQuery
        }
    }

internal sealed interface SearchRequest {
    data class Find(val query: String) : SearchRequest

    data class OpenLink(val route: String) : SearchRequest
}

/** O que fazer com o texto enviado: um link de playlist ou álbum do Spotify abre direto; o resto é buscado. */
internal fun searchRequest(text: String): SearchRequest? {
    val query = text.trim()
    if (query.isEmpty()) return null
    val link = SpotifyLinks.find(query)
    return if (link != null) SearchRequest.OpenLink(link.route) else SearchRequest.Find(query)
}
