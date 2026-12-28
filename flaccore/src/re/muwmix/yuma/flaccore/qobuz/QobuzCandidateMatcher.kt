package re.muwmix.yuma.flaccore.qobuz

import re.muwmix.yuma.flaccore.match.TitleParts
import re.muwmix.yuma.flaccore.model.TrackQuery
import java.text.Normalizer
import kotlin.math.abs

/*
 * Ported from Stash (GPL-3.0)
 * Original source: com.stash.data.download.lossless.qobuz.QobuzCandidateMatcher.kt
 */

/**
 * Scores how well a Qobuz catalog candidate matches a [TrackQuery].
 *
 * Operates on NEUTRAL candidate fields (title/artist/isrc/duration/streamable)
 * rather than any one source's wire type, so each source maps its own response
 * model into these parameters.
 */
object QobuzCandidateMatcher {

    private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")

    /** Threshold below which a candidate is rejected outright. */
    const val MIN_CONFIDENCE = 0.5f

    /**
     * Confidence score on [0.0, 1.0]. ISRC equality short-circuits to
     * 0.95 — same recording, same master, by definition. Otherwise
     * combines token-overlap on title and artist with a duration
     * penalty that downweights mismatched cuts (live, extended,
     * edits) without hard-rejecting them.
     *
     * @param candDurationSec candidate duration in SECONDS (Qobuz's unit).
     */
    fun confidence(
        query: TrackQuery,
        candTitle: String,
        candArtist: String,
        candIsrc: String?,
        candDurationSec: Int,
        candStreamable: Boolean,
        candVersion: String? = null,
    ): Float {
        if (!candStreamable) return 0f

        // ISRC match → highest possible non-1.0 score.
        val queryIsrc = query.isrc?.takeIf { it.isNotBlank() }
        val candidateIsrc = candIsrc?.takeIf { it.isNotBlank() }
        if (queryIsrc != null && candidateIsrc != null &&
            queryIsrc.equals(candidateIsrc, ignoreCase = true)
        ) {
            return 0.95f
        }

        // Versão diferente (ao vivo, remix, acústica, instrumental, sped up...) é outra música para
        // quem ouve: a tela mostraria a faixa pedida tocando outra gravação. O normalize() abaixo
        // apaga o que está entre parênteses, então a checagem usa o texto completo + o campo
        // "version" do Qobuz, antes de qualquer pontuação.
        if (versionMarkers(query.title) != versionMarkers("$candTitle ${candVersion.orEmpty()}")) {
            return 0f
        }

        // "(Pts. I-V)" e "(Pts. VI-IX)" só diferem no que o normalize() apaga.
        val queryParts = TitleParts.of(query.title)
        val candParts = TitleParts.of("$candTitle ${candVersion.orEmpty()}")
        if (queryParts.isNotEmpty() && candParts.isNotEmpty() && queryParts != candParts) return 0f

        // "Weightless - X Remix" (Spotify) e "Weightless (X Remix)" (catálogo) são a mesma gravação, mas o normalize() só
        // apaga os parênteses. Com o remix dito dos dois lados, compara-se quem remixou e o nome da música em separado.
        val queryRemix = remixLabel(query.title)
        val candRemix = remixLabel(if (candVersion.isNullOrBlank()) candTitle else "$candTitle ($candVersion)")
        val sameRemix = queryRemix != null && candRemix != null
        if (queryRemix != null && candRemix != null) {
            val queryRemixer = remixerWords(queryRemix)
            val candRemixer = remixerWords(candRemix)
            if (queryRemixer.isNotEmpty() && candRemixer.isNotEmpty() && queryRemixer.none { it in candRemixer }) return 0f
        }

        val normQueryTitle = normalize(query.title)
        val baseTitleSim = jaccard(normQueryTitle, normalize(candTitle))
        // O Qobuz separa título e versão (ex.: title="Weightless", version="jamesjamesjames Remix"),
        // enquanto o Spotify/YouTube junta ambos no título ("Weightless - jamesjamesjames Remix").
        val titleSim =
            if (sameRemix) {
                jaccard(normalize(withoutRemixLabel(query.title)), normalize(withoutRemixLabel(candTitle)))
            } else if (!candVersion.isNullOrBlank()) {
                maxOf(baseTitleSim, jaccard(normQueryTitle, normalize("$candTitle $candVersion")))
            } else {
                baseTitleSim
            }
        // Spotify often expands artist names with collaborators/eras
        // ("Diana Ross and the Supremes", "Joey Bada$$ feat. Jay
        // Electronica") while Qobuz indexes the canonical short form
        // ("The Supremes", "Joey Bada$$"). Plain jaccard penalises
        // these subset matches harshly — so we take the higher of
        // jaccard and subset-coverage. Subset coverage is gated on a
        // minimum smaller-set size to avoid spurious 1-word matches
        // (e.g. an artist named "Love" matching every track with
        // "Love" in the artist string).
        val artistSim = artistSimilarity(
            normalize(query.artist),
            normalize(candArtist),
        )

        // Duration similarity. Skip the penalty when query duration is
        // unknown (Stash sometimes lacks duration for stub tracks).
        val durationFactor: Float = run {
            val queryMs = query.durationMs ?: return@run 1.0f
            if (queryMs <= 0 || candDurationSec <= 0) return@run 1.0f
            val candidateMs = candDurationSec * 1000L
            val drift = abs(queryMs - candidateMs).toDouble() / queryMs.toDouble()
            // Sem ISRC igual, duração muito diferente é outra versão (estendida, ao vivo, edit):
            // baixar isso como se fosse a faixa pedida é trocar a música. Medido no app real:
            // 4:05 (YouTube) contra 4:52 (Qobuz) passava com 0.6 e baixava a versão errada.
            when {
                drift < 0.05 -> 1.0f      // <5% off — same recording almost certainly
                drift < 0.08 -> 0.85f     // 5-8% — silêncio/fade diferente entre lançamentos
                drift < 0.12 -> 0.55f     // 8-12% — só passa com título e artista exatos
                else -> 0f                // ≥12% — outra versão: rejeitada
            }
        }

        return (titleSim * artistSim * durationFactor)
    }

    // ── Pure-function helpers ────────────────────────────────────────────

    private val VERSION_MARKERS: List<Pair<String, Regex>> = listOf(
        "live" to Regex("""\b(live|ao vivo|en vivo|unplugged)\b"""),
        "remix" to Regex("""\b(remix|remixed|rmx|bootleg|vip mix)\b"""),
        "acoustic" to Regex("""\b(acoustic|acústic[oa]|acustic[oa])\b"""),
        "instrumental" to Regex("""\b(instrumental|karaoke|backing track)\b"""),
        "speed" to Regex("""\b(sped[ -]?up|speed up|slowed|nightcore|reverb)\b"""),
        "acapella" to Regex("""\b(a ?cappella|acapella)\b"""),
        "demo" to Regex("""\bdemo\b"""),
    )

    /**
     * Quais marcas de "outra versão" aparecem no texto. "Remastered" e "Radio Edit" ficam de fora
     * de propósito: é a mesma gravação (a diferença de duração já é tratada à parte).
     */
    fun versionMarkers(text: String): Set<String> {
        val lower = text.lowercase()
        return VERSION_MARKERS.filter { (_, regex) -> regex.containsMatchIn(lower) }.mapTo(HashSet()) { it.first }
    }

    /** Trecho entre parênteses/colchetes, ou depois de um traço. */
    private val TITLE_SEGMENT = Regex("""\s*[(\[]([^)\]]*)[)\]]|\s+[-–—]\s+([^(\[]*)""")

    /** Palavras de um rótulo de remix que não dizem quem remixou. */
    private val REMIX_COMMON_WORDS =
        setOf("remix", "remixed", "rmx", "bootleg", "vip", "mix", "edit", "version", "extended", "radio", "original", "club", "the")

    private fun MatchResult.isRemixLabel(): Boolean = "remix" in versionMarkers(value)

    /** "X Remix", esteja entre parênteses ou depois do traço; null quando o título não diz que é remix nesse formato. */
    private fun remixLabel(title: String): String? =
        TITLE_SEGMENT.findAll(title).firstOrNull { it.isRemixLabel() }?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }

    private fun withoutRemixLabel(title: String): String =
        TITLE_SEGMENT.replace(title) { if (it.isRemixLabel()) " " else it.value }

    private fun remixerWords(label: String): Set<String> =
        normalize(label).split(" ").filterTo(HashSet()) { it.isNotEmpty() && it !in REMIX_COMMON_WORDS }

    /**
     * Lowercase + strip parenthetical content, "feat./featuring"
     * suffixes, and non-alphanumeric characters; collapse whitespace.
     * Keeps Unicode letters/digits so non-Latin titles still tokenize
     * sensibly.
     */
    fun normalize(s: String): String =
        TrackQuery.stripTitleNoise(TrackQuery.stripArtistNoise(s))
            // "Café" e "Cafe" viram o mesmo token: remove acentos (NFD + marcas combinantes).
            .let { Normalizer.normalize(it, Normalizer.Form.NFD) }
            .replace(COMBINING_MARKS_REGEX, "")
            .lowercase()
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*\\]"), " ")
            .replace(TrackQuery.DASH_BENIGN_SUFFIX_REGEX, " ")
            .replace(Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b.*"), " ")
            // Elide within-word marks (straight + curly apostrophes)
            // BEFORE the punctuation-to-space pass, otherwise
            // contractions like "don't" tokenize as "don t" instead
            // of "dont" and pollute the Jaccard set.
            .replace(Regex("[''`]"), "")
            // v0.9.x: include \p{S} (Symbols, incl. Currency) so stylized artist
            // names like "¥$" (Kanye+Ty Dolla $ign), "$NOT", "+44", "!!!" survive
            // normalization. Without this they stripped to empty string and
            // artistSimilarity returned 0 for every catalog match, even when the
            // title was an exact hit. Punctuation (\p{P}) still gets stripped, so
            // commas/dashes/parens still tokenize correctly.
            .replace(Regex("[^\\p{L}\\p{N}\\p{S}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Jaccard similarity on whitespace-tokenized strings. */
    fun jaccard(a: String, b: String): Float {
        val setA = a.split(" ").filter { it.isNotEmpty() }.toSet()
        val setB = b.split(" ").filter { it.isNotEmpty() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0f
        val intersection = setA.intersect(setB).size.toFloat()
        val union = setA.union(setB).size.toFloat()
        return intersection / union
    }

    /**
     * Artist-aware similarity: max of plain jaccard and
     * subset-coverage. Returns 1.0 when the smaller artist string
     * is fully contained in the larger AND at least one shared
     * token is "distinctive" (length > 3). This is the common
     * Spotify-expansion vs Qobuz-canonical pattern:
     *
     *  - Spotify: "Diana Ross and the Supremes" → Qobuz: "The Supremes"
     *  - Spotify: "Joey Bada$$ feat. Jay Electronica" → Qobuz: "Joey Bada$$"
     *  - Spotify: "Ghostemane, Shakewell, Pouya" → Qobuz: "Ghostemane"
     *  - Spotify: "¥$, Kanye West, Ty Dolla $ign" → Qobuz: "¥$"
     *
     * Includes the single-canonical-artist case (Qobuz indexes
     * one lead artist where Spotify expands to a featuring list).
     * "Distinctive" gating guards against generic 1-3 char tokens
     * ("Air", "U2") spuriously matching unrelated acts that
     * happen to share that token.
     * Stylized short names with symbols (¥$, $NOT, +44) bypass the
     * length-only check via the non-alphanumeric clause — they're rare
     * enough to be safe matches.
     *
     * Final fallback is plain jaccard, so unrelated artists with
     * partial token overlap still score reasonably.
     */
    fun artistSimilarity(a: String, b: String): Float {
        val setA = a.split(" ").filter { it.isNotEmpty() }.toSet()
        val setB = b.split(" ").filter { it.isNotEmpty() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0f

        val intersection = setA.intersect(setB)
        val union = setA.union(setB)
        val jaccardScore = intersection.size.toFloat() / union.size.toFloat()

        val smallerSize = minOf(setA.size, setB.size)
        val smallerFullyCovered = intersection.size == smallerSize
        // Distinctive = length > 3 OR contains a non-alphanumeric character.
        // The second clause catches stylized short artist names like "¥$",
        // "$NOT", "+44" — they're unique enough not to spuriously match.
        // Common short generic tokens ("the", "u2") remain non-distinctive
        // since they're pure alphanumeric and short.
        val hasDistinctiveOverlap = intersection.any { token ->
            token.length > 3 || token.any { ch -> !ch.isLetterOrDigit() }
        }

        val coverageScore = if (smallerFullyCovered && hasDistinctiveOverlap) {
            1.0f
        } else {
            0f
        }

        return maxOf(jaccardScore, coverageScore)
    }
}
