package moe.rukamori.archivetune.spotify.parser

/**
 * Spotify devolve a descrição das playlists com HTML (links `<a href=spotify:playlist:...>`) e
 * entidades (`&amp;`, `&#x27;`). A interface mostra texto puro: sem as tags, com as entidades
 * decodificadas e sem espaços sobrando.
 */
object SpotifyText {
    private val tag = Regex("<[^>]*>")
    private val openTagAtEnd = Regex("<[^>]*$")
    private val numericEntity = Regex("&#(x[0-9a-fA-F]+|[0-9]+);")
    private val spaces = Regex("\\s+")
    private val named = mapOf(
        "&amp;" to "&",
        "&lt;" to "<",
        "&gt;" to ">",
        "&quot;" to "\"",
        "&apos;" to "'",
        "&nbsp;" to " ",
    )

    fun plain(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var text = raw.replace(tag, "").replace(openTagAtEnd, "")
        text = numericEntity.replace(text) { m ->
            val v = m.groupValues[1]
            val code = if (v.startsWith("x")) v.substring(1).toIntOrNull(16) else v.toIntOrNull()
            code?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: m.value
        }
        for ((entity, value) in named) text = text.replace(entity, value)
        return text.replace(spaces, " ").trim().takeIf { it.isNotEmpty() }
    }
}
