/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui

import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.isLocalMediaId

/**
 * O que vai no "Compartilhar" do player: o link da faixa na fonte dela, ou título e artista quando ela só existe
 * neste aparelho. Null quando não há nada útil para compartilhar.
 */
internal fun trackShareText(trackId: String, title: String, artist: String): String? = when {
    trackId.isBlank() -> null
    trackId.startsWith("local:") || trackId.isLocalMediaId() ->
        listOf(title, artist).filter { it.isNotBlank() }.joinToString(" - ").ifEmpty { null }
    else -> trackLink(trackId)
}

/** O endereço da faixa na fonte dela. Null quando ela só existe neste aparelho. */
internal fun trackLink(trackId: String): String? = when {
    trackId.isBlank() || trackId.startsWith("local:") || trackId.isLocalMediaId() -> null
    LikeSourceResolver.isSpotifyId(trackId) ->
        LikeSourceResolver.extractCleanSpotifyId(trackId)?.let { "https://open.spotify.com/track/$it" }
    else -> "https://music.youtube.com/watch?v=$trackId"
}
