package re.muwmix.yuma.flaccore.model

import re.muwmix.yuma.flaccore.match.TitleParts

/*
 * Ported from Stash (GPL-3.0)
 * Original source: com.stash.data.download.lossless.LosslessSource.kt
 */

/**
 * Identification fields for a track lookup. ISRC is the most precise
 * identifier — when present, sources should match by ISRC first, falling
 * back to artist+title fuzzy match only when no ISRC hit is found. Duration
 * is used to disambiguate "studio vs live" type mismatches.
 */
data class TrackQuery(
    val artist: String,
    val title: String,
    val album: String? = null,
    val isrc: String? = null,
    val durationMs: Long? = null,
    /** Explicit-content identity when known; null means the source cannot verify it. */
    val explicit: Boolean? = null,
) {
    /**
     * The proxy search terms to try for this query, in priority order.
     *
     * - When an [isrc] is present it leads as the precise index key, followed
     *   by text-based fallbacks so a missing ISRC entry still resolves.
     * - The FULL artist credit is tried first ("Tyler, The Creator Foo"),
     *   so single artists whose name contains a comma still match.
     * - Then, for multi-artist credits joined with commas (e.g.
     *   "¥$, Kanye West, Ty Dolla $ign"), a fallback using only the PRIMARY
     *   artist (text before the first comma → "¥$") is appended.
     * - Duplicates are removed while preserving priority order.
     */
    fun searchTerms(): List<String> = buildList {
        isrc?.takeIf { it.isNotBlank() }?.let(::add)
        // Metadados vindos do YouTube: "Artista - Topic", "ArtistaVEVO", "(Official Video)", "[HD]".
        val artist = stripArtistNoise(this@TrackQuery.artist)
        val title = stripTitleNoise(this@TrackQuery.title)
        val full = "$artist $title".trim()
        add(full)
        val primary = artist.substringBefore(",").trim()
        if (primary.isNotEmpty() && !primary.equals(artist.trim(), ignoreCase = true)) {
            add("$primary $title".trim())
        }
        val cleanTitle = stripBenignTitleSuffixes(title)
        val queryArtist = primary.ifEmpty { artist.trim() }
        if (cleanTitle.isNotEmpty() && !cleanTitle.equals(title.trim(), ignoreCase = true)) {
            add("$queryArtist $cleanTitle".trim())
        }
        // O catálogo escreve "Pts. 1-5" onde o YouTube escreve "(Pts. I-V)" e não acha um pelo outro.
        if (TitleParts.of(title).isNotEmpty()) {
            add("$queryArtist ${TitleParts.withArabicNumbers(title)}".trim())
            TitleParts.withoutBrackets(title).takeIf { it.isNotEmpty() }?.let { add("$queryArtist $it".trim()) }
        }
        // Último recurso: sem nenhuma marca entre parênteses/colchetes ("(Slowed + Reverb)", "[Rádio]"...).
        // O matcher ainda confere versão e duração, então isso só amplia a busca.
        normalizedTitle(title).takeIf { it.isNotEmpty() && !it.equals(cleanTitle, ignoreCase = true) }
            ?.let { add("$queryArtist $it".trim()) }
    }.distinct()

    companion object {
        private val PAREN_BENIGN_REGEX = Regex(
            // "part." e "com" são o "feat." do YouTube Music em português ("Young, Wild & Free (part. Bruno Mars)").
            """\s*\((?:feat\.?|ft\.?|featuring|part\.|com\b|with|from\b|remaster(?:ed)?|\d{4}\s+remaster(?:ed)?|single\s+version|album\s+version|radio\s+edit)[^)]*\)""",
            RegexOption.IGNORE_CASE,
        )
        private val BRACKET_REGEX = Regex("""\s*\[[^\]]*]""")
        internal val DASH_BENIGN_SUFFIX_REGEX = Regex(
            """\s+-\s+(?:from\b.*|\d{4}\s+remaster(?:ed)?.*|remaster(?:ed)?.*|.*?\b(?:version|edit)\b.*|(?:original|album|radio)(?:\s+\w+)*\s+mix.*|spider-man\b.*|.*?soundtrack.*)""",
            RegexOption.IGNORE_CASE,
        )

        private val ARTIST_NOISE_REGEX = Regex("""(?i)\s*-\s*topic\s*$|\s*vevo\s*$""")
        private val TITLE_NOISE_REGEX = Regex(
            """(?i)\s*[(\[]\s*(?:official\s+(?:music\s+)?(?:video|audio)|official\s+lyrics?\s+video|lyrics?\s+video|visualizer|hd|hq|4k)\s*[)\]]|\s+-\s+official\s+(?:music\s+)?(?:video|audio)\s*$""",
        )

        /** Remove sufixos de canal do YouTube ("- Topic", "VEVO") do nome do artista. */
        fun stripArtistNoise(rawArtist: String): String =
            rawArtist.replace(ARTIST_NOISE_REGEX, "").trim().ifEmpty { rawArtist.trim() }

        /** Remove marcas de vídeo do YouTube ("(Official Video)", "[HD]", "[4K]"...) do título. */
        fun stripTitleNoise(rawTitle: String): String =
            rawTitle
                .replace(TITLE_NOISE_REGEX, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifEmpty { rawTitle.trim() }

        private val ANY_BRACKETS_REGEX = Regex("""\s*[(\[][^)\]]*[)\]]""")

        /**
         * Título para a busca textual: sem participações ("(part. X)", "(feat. X)", "(ft. X)"),
         * sem "- 2004 Remaster" e sem qualquer marca entre parênteses ou colchetes.
         */
        fun normalizedTitle(rawTitle: String): String =
            stripBenignTitleSuffixes(stripTitleNoise(rawTitle))
                .replace(ANY_BRACKETS_REGEX, " ")
                .replace(DASH_BENIGN_SUFFIX_REGEX, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifEmpty { rawTitle.trim() }

        fun stripBenignTitleSuffixes(rawTitle: String): String =
            rawTitle
                .replace(PAREN_BENIGN_REGEX, " ")
                .replace(BRACKET_REGEX, " ")
                .replace(DASH_BENIGN_SUFFIX_REGEX, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifEmpty { rawTitle.trim() }
    }
}

/**
 * Audio format expected from the source.
 */
data class AudioFormat(
    val id: String,
    val codec: String,
    val bitrateKbps: Int? = null,
    val bitsPerSample: Int? = null,
    val sampleRateHz: Int? = null,
) {
    val isLossless: Boolean
        get() = codec.lowercase() in LOSSLESS_CODECS

    companion object {
        val LOSSLESS_CODECS = setOf("flac", "alac", "wav", "ape", "tta", "wv", "aiff")
    }
}

/**
 * Snapshot of a source's rate-limit state.
 */
data class RateLimitState(
    val tokensAvailable: Double,
    val msUntilNextToken: Long,
    val isCircuitBroken: Boolean,
    val msUntilUnblock: Long,
    val recentFailures: Int,
)
