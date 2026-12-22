/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lrclib.models

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
data class Track(
    val id: Int,
    val trackName: String,
    val artistName: String,
    val duration: Double? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

internal fun List<Track>.bestMatchingFor(duration: Int): Track? {
    if (isEmpty()) return null

    if (duration == -1) {
        return firstOrNull { it.syncedLyrics != null } ?: firstOrNull()
    }

    return closestInDuration(duration)
}

internal fun List<Track>.bestMatchingFor(
    duration: Int,
    trackName: String? = null,
    artistName: String? = null,
): Track? {
    if (isEmpty()) return null

    if (duration == -1) {
        if (trackName != null && artistName != null) {
            return findBestMatch(trackName, artistName)
        }
        return firstOrNull { it.syncedLyrics != null } ?: firstOrNull()
    }

    return closestInDuration(duration)
}

/** Até 2 s de diferença é a mesma gravação: entre essas, a letra com tempos vale mais que 1 s de precisão. */
private fun List<Track>.closestInDuration(duration: Int): Track? =
    filter { it.duration != null && abs(it.duration.toInt() - duration) <= 2 }
        .minWithOrNull(
            compareBy<Track> { it.syncedLyrics.isNullOrBlank() }
                .thenBy { abs(it.duration!!.toInt() - duration) },
        )

private val FEATURED_IN_BRACKETS =
    Regex(
        """\s*[(\[]\s*(?:(?:feat|ft)\.?|featuring|part\.(?!\s*(?:\d|[ivx]+\b)))\s[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
private val FEATURED_AT_END = Regex("""\s+(?:feat\.?|ft\.|featuring)\s.*$""", RegexOption.IGNORE_CASE)

/** Título sem a participação: "Go (part. Blood Diamonds)" vira "Go"; "Song (Part. 2)" continua igual. */
internal fun searchableTitle(title: String): String =
    title
        .replace(FEATURED_IN_BRACKETS, "")
        .replace(FEATURED_AT_END, "")
        .trim()
        .ifBlank { title }

internal fun primaryArtist(artist: String): String = artist.substringBefore(", ").trim().ifBlank { artist }

private fun List<Track>.findBestMatch(
    trackName: String,
    artistName: String,
): Track? {
    val normalizedTrackName = trackName.trim().lowercase()
    val normalizedArtistName = artistName.trim().lowercase()

    return maxByOrNull { track ->
        var score = 0.0

        val trackNameSimilarity =
            calculateSimilarity(
                normalizedTrackName,
                track.trackName.trim().lowercase(),
            )

        val artistNameSimilarity =
            calculateSimilarity(
                normalizedArtistName,
                track.artistName.trim().lowercase(),
            )

        score = (trackNameSimilarity + artistNameSimilarity) / 2.0

        if (track.syncedLyrics != null) score += 0.1

        score
    }?.takeIf { track ->
        val trackNameSimilarity =
            calculateSimilarity(
                normalizedTrackName,
                track.trackName.trim().lowercase(),
            )
        val artistNameSimilarity =
            calculateSimilarity(
                normalizedArtistName,
                track.artistName.trim().lowercase(),
            )

        (trackNameSimilarity + artistNameSimilarity) / 2.0 > 0.6
    }
}

private fun calculateSimilarity(
    str1: String,
    str2: String,
): Double {
    if (str1 == str2) return 1.0
    if (str1.isEmpty() || str2.isEmpty()) return 0.0

    val containsScore =
        when {
            str1.contains(str2) || str2.contains(str1) -> 0.8
            else -> 0.0
        }

    val maxLength = maxOf(str1.length, str2.length)
    val distance = levenshteinDistance(str1, str2)
    val distanceScore = 1.0 - (distance.toDouble() / maxLength)

    return maxOf(containsScore, distanceScore)
}

private fun levenshteinDistance(
    str1: String,
    str2: String,
): Int = re.muwmix.yuma.core.common.math.levenshteinDistance(str1, str2)
