package moe.rukamori.archivetune.download

/**
 * Calcula quantas faixas de uma playlist já estão offline e quantas novidades ainda faltam baixar.
 */
data class PlaylistDelta(
    val downloadedCount: Int,
    val missingCount: Int,
    val totalCount: Int,
) {
    /** Verdadeiro quando a playlist já foi parcialmente baixada e tem faixas novas para sincronizar. */
    val hasNewTracksToSync: Boolean
        get() = downloadedCount > 0 && missingCount > 0
}

object PlaylistDeltaCalculator {
    fun compute(
        trackIds: Collection<String>,
        downloadedIds: Set<String>,
    ): PlaylistDelta {
        val unique = trackIds.filter(String::isNotBlank).distinct()
        if (unique.isEmpty()) return PlaylistDelta(0, 0, 0)
        val downloaded = unique.count { it in downloadedIds }
        return PlaylistDelta(
            downloadedCount = downloaded,
            missingCount = (unique.size - downloaded).coerceAtLeast(0),
            totalCount = unique.size,
        )
    }

    /**
     * Variante para playlists do Spotify onde cada faixa pode estar gravada no banco tanto pelo
     * placeholder (`spotify:<id>`) quanto pelo `youtubeId` resolvido.
     */
    fun computeWithAliases(
        trackIdGroups: Collection<Collection<String>>,
        downloadedIds: Set<String>,
    ): PlaylistDelta {
        if (trackIdGroups.isEmpty()) return PlaylistDelta(0, 0, 0)
        var total = 0
        var downloaded = 0
        val seenPrimary = hashSetOf<String>()
        for (aliases in trackIdGroups) {
            val clean = aliases.filter(String::isNotBlank)
            val primary = clean.firstOrNull() ?: continue
            if (!seenPrimary.add(primary)) continue
            total++
            if (clean.any { it in downloadedIds }) {
                downloaded++
            }
        }
        return PlaylistDelta(
            downloadedCount = downloaded,
            missingCount = (total - downloaded).coerceAtLeast(0),
            totalCount = total,
        )
    }
}
