package re.muwmix.yuma.utils

private val ID_IN_QUERY = Regex("[?&]v=([A-Za-z0-9_-]{11})(?:[&#]|$)")
private val ID_IN_PATH = Regex("(?:youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})(?:[?&#/]|$)")

/**
 * O id do vídeo em um link do YouTube ou do YouTube Music, em qualquer das formas comuns. Null para o resto, inclusive
 * link de outro site.
 *
 * Adaptado do Meld (GPL-3.0), https://github.com/FrancescoGrazioso/Meld
 */
internal fun youtubeVideoId(text: String): String? {
    val link = text.trim()
    val host = link.substringAfter("://", link).substringBefore('/').substringBefore('?').lowercase()
    if (host != "youtu.be" && host != "youtube.com" && !host.endsWith(".youtube.com")) return null
    return ID_IN_QUERY.find(link)?.groupValues?.get(1) ?: ID_IN_PATH.find(link)?.groupValues?.get(1)
}

/** O texto é um link, e não palavras de busca. */
internal fun looksLikeLink(text: String): Boolean = text.trim().let { "://" in it || youtubeVideoId(it) != null }

