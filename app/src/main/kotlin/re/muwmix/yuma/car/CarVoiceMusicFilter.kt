package re.muwmix.yuma.car

import java.text.Normalizer
import java.util.Locale

/**
 * Garante que a busca por voz no Modo Carro toque **apenas música** — bloqueando episódios de
 * podcast, programas de entrevista/comentário ("história da música", react, review), compilações
 * de fãs e vídeos/podcasts em alfabetos não-latinos (árabe, hindi/devanagari, cirílico, CJK)
 * que apenas mencionam o nome do artista ou faixa.
 */
object CarVoiceMusicFilter {
    private const val MAX_MUSIC_DURATION_SEC = 12 * 60 // 12 min: músicas reais; podcasts/sets costumam passar disso

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM = Regex("[^a-z0-9\\s]+")
    private val MULTI_SPACE = Regex("\\s+")

    // Sufixos de versão/upload comuns no YouTube Music que impedem casamento exato com arquivos FLAC locais.
    private val TITLE_NOISE_REGEX =
        Regex(
            """[\(\[\{][^)\]\}]*\b(official|oficial|video|audio|lyric|lyrics|letra|remaster(?:ed)?|hd|4k|hq|visualizer|clipe|clip|version|versao|mv|topic)\b[^)\]\}]*[\)\]\}]""",
            RegexOption.IGNORE_CASE,
        )

    private val ALLOWED_SUMMARY_SHELVES = setOf(
        "songs",
        "song",
        "musicas",
        "musica",
        "canciones",
        "cancion",
        "chansons",
        "lieder",
        "brani",
        "top result",
        "top results",
        "principal resultado",
        "principais resultados",
        "melhor resultado",
    )

    private val BLOCKED_SUMMARY_SHELVES = setOf(
        "episodes",
        "episodios",
        "podcasts",
        "podcast",
        "videos",
        "video",
        "community playlists",
        "playlists da comunidade",
        "profiles",
        "perfis",
        "artists",
        "artistas",
        "albums",
        "albuns",
    )

    // Padrões de data usados pelo YouTube Music no campo "artist" de episódios de podcast.
    // Exemplos reais observados nos logs: "22 de jan. de 2025", "26 de nov.", "20 de set. de 2024".
    private val DATE_LIKE_ARTIST_PATTERNS = listOf(
        Regex("""^\d{1,2}\s+de\s+[a-z]{3,10}\.?(\s+de\s+\d{4})?$"""),
        Regex("""^[a-z]{3,9}\.?\s+\d{1,2},?\s*(\d{4})?$"""),
        Regex("""^\d{1,2}\s+[a-z]{3,9}\.?\s+\d{4}$"""),
        Regex("""^\d{4}$"""),
        Regex("""^(ha\s+\d+|.*\b(days?|weeks?|months?|years?|hours?|dias?|semanas?|meses?|anos?|horas?)\s+ago\b)"""),
        Regex("""^ha\s+\d+\s+(minuto|hora|dia|semana|mes|ano)s?$"""),
    )

    private val PODCAST_OR_COMMENTARY_KEYWORDS = listOf(
        "podcast",
        "comedypodcast",
        "episodio",
        "episode",
        "entrevista",
        "interview",
        "ask me anything",
        "historia da musica",
        "a historia de",
        "a profunda mensagem",
        "significado da musica",
        "por tras da musica",
        "sobre a musica",
        "behind the song",
        "song meaning",
        "meaning of",
        "explained",
        "explicada",
        "explicado",
        "analise da musica",
        "analise musical",
        "reagindo",
        "reacao",
        "reaction",
        "react",
        "review",
        "comentando",
        "comentario",
        "making of",
        "documentario",
        "documentary",
        "concert setlist",
        "full concert",
        "full album",
        "fan edits",
        "fan edit",
        "cortes do",
        "cortes de",
        "podpah",
        "flow podcast",
    )

    private val EPISODE_NUMBER_REGEX = Regex("""\bep\.?\s*\d{1,4}\b""")

    private val SLOWED_OR_EDIT_MARKERS = listOf(
        "slowed",
        "sped up",
        "nightcore",
        "8d audio",
        "1 hour",
        "1 hora",
    )

    /**
     * Filtra prateleiras do `YouTube.searchSummary` na busca por voz para impedir que
     * prateleiras de "Episódios", "Podcasts" ou "Vídeos" entrem na fila musical.
     */
    fun isAllowedSummaryShelf(
        shelfTitle: String,
        isTopResults: Boolean,
    ): Boolean {
        if (isTopResults) return true
        val norm = normalizeNfkc(shelfTitle)
        if (norm.isBlank()) return false
        if (norm in BLOCKED_SUMMARY_SHELVES) return false
        return norm in ALLOWED_SUMMARY_SHELVES
    }

    /**
     * Valida se um item retornado pelo YouTube Music é realmente uma música (e não um podcast,
     * entrevista, análise/comentário, compilação longa ou programa em outro alfabeto).
     */
    fun isValidMusicTrack(
        title: String,
        artist: String,
        album: String? = null,
        durationSec: Int? = null,
        musicVideoType: String? = null,
        query: String = "",
    ): Boolean {
        if (title.isBlank()) return false

        // 1) Tipo explícito de vídeo/episódio do YouTube Music
        val typeUpper = musicVideoType?.uppercase(Locale.ROOT).orEmpty()
        if (typeUpper.contains("PODCAST") || typeUpper.contains("EPISODE")) {
            return false
        }

        // 2) Duração: rejeita episódios/sets longos (>12 min) e itens sem duração quando não são ATV oficial
        if (durationSec != null && (durationSec <= 0 || durationSec > MAX_MUSIC_DURATION_SEC)) {
            return false
        }

        val normQuery = normalizeNfkc(query)
        val normTitle = normalizeNfkc(title)
        val normArtist = normalizeNfkc(artist)
        val normAlbum = normalizeNfkc(album.orEmpty())

        // 3) Artista com cara de data de publicação = episódio de podcast no YouTube Music
        if (normArtist.isNotBlank() && isDateLikeArtist(normArtist)) {
            return false
        }

        // 4) Bloqueio de escrita não-latina (árabe, hindi/devanagari, cirílico, CJK, etc.) quando o pedido foi latino
        if (isLatinQuery(query) && (hasSubstantialNonLatinScript(title) || hasSubstantialNonLatinScript(artist))) {
            return false
        }

        // 5) Palavras-chave de podcast, entrevista, história/comentário da música, reação, fan edit
        val combinedMeta = "$normTitle $normArtist $normAlbum"
        if (EPISODE_NUMBER_REGEX.containsMatchIn(normTitle) && !EPISODE_NUMBER_REGEX.containsMatchIn(normQuery)) {
            return false
        }
        for (kw in PODCAST_OR_COMMENTARY_KEYWORDS) {
            if (combinedMeta.contains(kw) && !normQuery.contains(kw)) {
                return false
            }
        }
        if (normTitle.startsWith("best of ") && !normQuery.contains("best of")) {
            return false
        }

        // 6) Edições "slowed + reverb" / "sped up" / "1 hour" só se o usuário pediu explicitamente
        for (marker in SLOWED_OR_EDIT_MARKERS) {
            if (normTitle.contains(marker) && !normQuery.contains(marker)) {
                return false
            }
        }

        // 7) Item sem duração e sem musicVideoType oficial (ATV/OMV) normalmente é podcast/compilação solta do summary
        if (durationSec == null && typeUpper != "MUSIC_VIDEO_TYPE_ATV" && typeUpper != "MUSIC_VIDEO_TYPE_OMV") {
            return false
        }

        return true
    }

    /**
     * Limpa sufixos de vídeo/remaster/áudio e dobra fontes estilizadas (NFKC) para cruzar
     * resultados do YouTube com a biblioteca local/FLAC baixada.
     */
    fun cleanTitleForLocalMatch(title: String): String {
        val stripped = TITLE_NOISE_REGEX.replace(title, " ")
        return normalizeNfkc(stripped)
    }

    internal fun isDateLikeArtist(normArtist: String): Boolean =
        DATE_LIKE_ARTIST_PATTERNS.any { it.matches(normArtist) }

    internal fun isLatinQuery(query: String): Boolean {
        var latinCount = 0
        var nonLatinLetterCount = 0
        for (ch in query) {
            if (!Character.isLetter(ch)) continue
            if (isNonLatinMusicBlockingScript(ch)) {
                nonLatinLetterCount++
            } else {
                latinCount++
            }
        }
        return latinCount > 0 && nonLatinLetterCount == 0
    }

    internal fun hasSubstantialNonLatinScript(text: String): Boolean {
        var nonLatinCount = 0
        for (ch in text) {
            if (Character.isLetter(ch) && isNonLatinMusicBlockingScript(ch)) {
                nonLatinCount++
                if (nonLatinCount >= 2) return true
            }
        }
        return false
    }

    private fun isNonLatinMusicBlockingScript(ch: Char): Boolean {
        val block = Character.UnicodeBlock.of(ch) ?: return false
        return block == Character.UnicodeBlock.ARABIC ||
            block == Character.UnicodeBlock.ARABIC_SUPPLEMENT ||
            block == Character.UnicodeBlock.ARABIC_EXTENDED_A ||
            block == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A ||
            block == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B ||
            block == Character.UnicodeBlock.DEVANAGARI ||
            block == Character.UnicodeBlock.DEVANAGARI_EXTENDED ||
            block == Character.UnicodeBlock.BENGALI ||
            block == Character.UnicodeBlock.GURMUKHI ||
            block == Character.UnicodeBlock.GUJARATI ||
            block == Character.UnicodeBlock.TAMIL ||
            block == Character.UnicodeBlock.TELUGU ||
            block == Character.UnicodeBlock.KANNADA ||
            block == Character.UnicodeBlock.MALAYALAM ||
            block == Character.UnicodeBlock.CYRILLIC ||
            block == Character.UnicodeBlock.CYRILLIC_SUPPLEMENTARY ||
            block == Character.UnicodeBlock.HEBREW ||
            block == Character.UnicodeBlock.THAI ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
            block == Character.UnicodeBlock.GREEK
    }

    internal fun normalizeNfkc(input: String): String {
        val compatibility = Normalizer.normalize(input, Normalizer.Form.NFKC)
        val decomposed = Normalizer.normalize(compatibility.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val noDiacritics = DIACRITICS.replace(decomposed, "")
        return NON_ALNUM.replace(noDiacritics, " ").replace(MULTI_SPACE, " ").trim()
    }
}
