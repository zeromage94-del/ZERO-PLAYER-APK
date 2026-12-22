package re.muwmix.yuma.playback.queue

import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata
import kotlin.math.abs
import kotlin.math.min

/**
 * Decide qual música é a versão de estúdio de um videoclipe: mesmo título, mesmo artista e duração compatível.
 *
 * Baseado em SongCounterparts, do Square (GPL-3.0, https://github.com/Lelonio/Square).
 */
internal object SongCounterpartMatcher {
    /** Um clipe tem capa de vídeo; faixas vindas do banco não guardam [MediaMetadata.isMusicVideo]. */
    fun isMusicVideo(metadata: MediaMetadata): Boolean =
        metadata.isMusicVideo || metadata.thumbnailUrl?.contains(VIDEO_THUMBNAIL) == true

    fun searchQuery(video: MediaMetadata): String =
        "${songTitle(video)} ${video.artists.firstOrNull()?.name.orEmpty()}".trim()

    fun pick(
        video: MediaMetadata,
        candidates: List<SongItem>,
    ): SongItem? = candidates.take(MAX_CANDIDATES).firstOrNull { it.id != video.id && isSongOf(video, it) }

    /** Título do clipe como título de música: sem "(Official Video)", sem "Artista - " na frente. */
    private fun songTitle(video: MediaMetadata): String {
        var clean = video.title.replace(VideoTag, " ").replace(TrailingVideoTag, " ").replace(FeaturingTag, " ")
        // O canal pode se chamar "GrimesVEVO" ou "Grimes - Topic" e o título começar só por "Grimes - ".
        val prefix = ArtistPrefix.find(clean)
        if (prefix != null && video.artists.any { channelName(it.name) == squash(prefix.groupValues[1]) }) {
            clean = clean.substring(prefix.range.last + 1)
        }
        return clean.replace(Spaces, " ").trim().ifEmpty { video.title }
    }

    private fun isSongOf(
        video: MediaMetadata,
        song: SongItem,
    ): Boolean {
        val wanted = squash(songTitle(video))
        val got = squash(song.title.replace(FeaturingTag, " "))
        if (wanted.isEmpty() || got.isEmpty()) return false
        val sameTitle = wanted == got
        if (!sameTitle && (min(wanted.length, got.length) < 4 || !(wanted.contains(got) || got.contains(wanted)))) return false
        // Uma versão ao vivo, remix ou acelerada tem o mesmo título e não é a mesma gravação.
        if (reworksIn(video.title) != reworksIn(song.title)) return false
        if (!sameArtist(video, song)) return false

        val videoSeconds = video.duration.takeIf { it > 0 } ?: return sameTitle
        val songSeconds = song.duration?.takeIf { it > 0 } ?: return sameTitle
        if (abs(videoSeconds - songSeconds) <= DURATION_SLACK_SECONDS) return true
        // Clipes com cenas chegam ao dobro da música: só com o título idêntico.
        return sameTitle && songSeconds < videoSeconds && songSeconds >= videoSeconds * LONG_VIDEO_MIN_RATIO
    }

    private fun sameArtist(
        video: MediaMetadata,
        song: SongItem,
    ): Boolean {
        val channels = video.artists.map { channelName(it.name) }
        val videoTitle = squash(video.title)
        return song.artists.any { credited ->
            val name = squash(credited.name)
            name.isNotEmpty() && (channels.any { it == name || (name.length >= 4 && it.contains(name)) } || (name.length >= 4 && videoTitle.contains(name)))
        }
    }

    private fun reworksIn(title: String): Set<String> {
        val squashed = squash(title)
        return ReworksAnywhere.filterTo(mutableSetOf()) { it in squashed } +
            ReworksAsWords.filterValues { it.containsMatchIn(title) }.keys
    }

    private fun channelName(name: String): String = squash(name).let { it.replace(ChannelNoise, "").ifEmpty { it } }

    private fun squash(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

    private const val VIDEO_THUMBNAIL = "ytimg.com/vi"
    /** A busca do YouTube traz a música certa fora de ordem, às vezes depois de faixas sem relação. */
    private const val MAX_CANDIDATES = 20
    private const val DURATION_SLACK_SECONDS = 75
    private const val LONG_VIDEO_MIN_RATIO = 0.45

    private val ArtistPrefix = Regex("^\\s*(.+?)\\s*(?:\\s[-–—]|[:|–—])\\s*")
    private val Spaces = Regex("\\s+")
    private val VideoTag = Regex(
        "[(\\[][^)\\]]*(official|oficial|video|vídeo|lyric|letra|audio|áudio|visuali[sz]er|\\bmv\\b|\\bhd\\b|\\b4k\\b|clip)[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    /** " - Official Video" no fim, sem parênteses. "Video" sozinho não conta: pode ser o nome da música. */
    private val TrailingVideoTag = Regex(
        "\\s[-–—|]\\s*[^-–—|]*\\b(official|oficial|music video|lyric video|v[ií]deo ?clipe?|visuali[sz]er)\\b[^-–—|]*$",
        RegexOption.IGNORE_CASE,
    )
    private val FeaturingTag = Regex("[(\\[]\\s*(feat|ft|featuring|part|com|with)\\b\\.?\\s+[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    private val ChannelNoise = Regex("vevo|topic|official|oficial|music|tv$")
    private val ReworksAnywhere = listOf(
        "slowed", "reverb", "spedup", "speedup", "nightcore", "daycore", "remix", "bassboost", "karaoke", "karaokê",
        "instrumental", "acapella", "acappella", "mashup", "8daudio", "extended", "chopped", "aovivo", "acústic", "acoustic",
    )
    private val ReworksAsWords = listOf("live", "cover", "8d", "loop", "edit", "hour", "hours", "hora", "horas").associateWith {
        Regex("\\b$it\\b", RegexOption.IGNORE_CASE)
    }
}
