package re.muwmix.yuma.car

import java.text.Normalizer
import java.util.Locale

sealed interface CarVoiceCommand {
    data class PlayQuery(
        val query: String,
        val preferOnline: Boolean = false,
        val offlineOnly: Boolean = false,
        val playNext: Boolean = false,
        val hadWakeWord: Boolean = false,
    ) : CarVoiceCommand

    data class PlayPlaylist(
        val query: String,
        val hadWakeWord: Boolean = false,
    ) : CarVoiceCommand

    data class PlayAlbum(
        val query: String,
        val hadWakeWord: Boolean = false,
    ) : CarVoiceCommand

    data object StartRadio : CarVoiceCommand
    data object DownloadCurrent : CarVoiceCommand
    data object Next : CarVoiceCommand
    data object Previous : CarVoiceCommand
    data object Pause : CarVoiceCommand
    data object Resume : CarVoiceCommand
    data object Like : CarVoiceCommand
    data object ToggleShuffle : CarVoiceCommand
}

/**
 * Interpreta comandos de voz em português e inglês para o Modo Carro:
 * - Suporta palavra de ativação configurável (ex.: "Sentra, tocar Creep do Radiohead", "Ei Sentra, próxima").
 * - Extrai modificadores ("no YouTube", "nos downloads", "na fila / próxima música").
 * - Fornece pontuação multi-palavra para localizar faixas nos downloads locais mesmo quando título e artista vêm juntos.
 */
object CarVoiceCommandParser {
    const val DEFAULT_WAKE_WORD = "Sentra"

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM = Regex("[^a-z0-9\\s]+")
    private val MULTI_SPACE = Regex("\\s+")

    private val WAKE_GREETINGS = listOf("ok", "ei", "hey", "oi", "ola", "fala")

    private val NEXT_EXACT = setOf("proxima", "proxima musica", "pular", "pula", "avancar", "avanca", "next", "skip")
    private val PREV_EXACT = setOf("anterior", "musica anterior", "voltar", "volta", "previous", "back")
    private val PAUSE_EXACT = setOf("pausar", "pausa", "parar", "para", "pause", "stop")
    private val RESUME_EXACT = setOf("continuar", "continua", "retomar", "retoma", "tocar", "toca", "play", "resume")
    private val LIKE_EXACT = setOf("curtir", "curte", "favoritar", "favorita", "gostei", "like")
    private val SHUFFLE_EXACT = setOf("aleatorio", "modo aleatorio", "embaralhar", "embaralha", "shuffle")
    private val RADIO_EXACT = setOf(
        "radio",
        "iniciar radio",
        "tocar radio",
        "toca radio",
        "radio dessa musica",
        "radio desta musica",
        "musicas parecidas",
        "tocar parecidas",
        "toca parecidas",
        "start radio",
        "play radio",
    )
    private val DOWNLOAD_EXACT = setOf(
        "baixar",
        "baixa",
        "baixar musica",
        "baixa musica",
        "baixar essa musica",
        "baixa essa musica",
        "baixar esta musica",
        "baixa esta musica",
        "baixar em flac",
        "baixa em flac",
        "baixar flac",
        "download",
        "download song",
        "download this song",
    )

    private val PLAYLIST_PREFIXES = listOf(
        "tocar a playlist ",
        "toca a playlist ",
        "abrir a playlist ",
        "abre a playlist ",
        "colocar a playlist ",
        "coloca a playlist ",
        "botar a playlist ",
        "bota a playlist ",
        "tocar playlist ",
        "toca playlist ",
        "abrir playlist ",
        "abre playlist ",
        "colocar playlist ",
        "coloca playlist ",
        "botar playlist ",
        "bota playlist ",
        "tocar lista ",
        "toca lista ",
        "play playlist ",
        "playlist ",
    )

    private val ALBUM_PREFIXES = listOf(
        "tocar o album ",
        "toca o album ",
        "abrir o album ",
        "abre o album ",
        "colocar o album ",
        "coloca o album ",
        "tocar album ",
        "toca album ",
        "abrir album ",
        "abre album ",
        "colocar album ",
        "coloca album ",
        "play album ",
        "album ",
    )

    private val PLAY_NEXT_PREFIXES = listOf(
        "colocar na fila ",
        "coloca na fila ",
        "botar na fila ",
        "bota na fila ",
        "adicionar na fila ",
        "adiciona na fila ",
        "tocar depois ",
        "toca depois ",
        "proxima musica ",
        "tocar a seguir ",
        "play next ",
        "queue ",
    )

    private val PLAY_PREFIXES = listOf(
        "quero ouvir a musica ",
        "quero ouvir ",
        "tocar a musica ",
        "toca a musica ",
        "colocar a musica ",
        "coloca a musica ",
        "botar a musica ",
        "bota a musica ",
        "reproduzir a musica ",
        "puxar a musica ",
        "puxa a musica ",
        "buscar a musica ",
        "busca a musica ",
        "tocar musica ",
        "toca musica ",
        "colocar musica ",
        "coloca musica ",
        "botar musica ",
        "bota musica ",
        "puxar musica ",
        "puxa musica ",
        "tocar ",
        "toca ",
        "colocar ",
        "coloca ",
        "botar ",
        "bota ",
        "reproduzir ",
        "reproduz ",
        "ouvir ",
        "ouve ",
        "puxar ",
        "puxa ",
        "buscar ",
        "busca ",
        "procurar ",
        "procura ",
        "play song ",
        "play ",
    )

    private val YOUTUBE_MODIFIERS = listOf(
        " no youtube music",
        " do youtube music",
        " pelo youtube music",
        " no youtube",
        " do youtube",
        " pelo youtube",
        " on youtube music",
        " on youtube",
        " online",
    )

    private val OFFLINE_MODIFIERS = listOf(
        " nos meus downloads",
        " nos downloads",
        " dos meus downloads",
        " dos downloads",
        " no meu download",
        " baixadas",
        " baixada",
        " offline",
        " local",
        " locais",
    )

    private val CONNECTOR_REGEX = Regex("\\b(da banda|do artista|da|do|de|por|by)\\b")

    fun parse(
        rawText: String,
        wakeWord: String = DEFAULT_WAKE_WORD,
        requireWakeWord: Boolean = false,
    ): CarVoiceCommand? {
        val original = rawText.trim()
        if (original.isBlank()) return null

        val normFull = normalize(original)
        if (normFull.isBlank()) return null

        val normWake = normalize(wakeWord).ifBlank { normalize(DEFAULT_WAKE_WORD) }
        val (hadWake, bodyNorm) = stripWakeWord(normFull, normWake)
        if (requireWakeWord && !hadWake) return null
        if (bodyNorm.isBlank()) return null

        when (bodyNorm) {
            in NEXT_EXACT -> return CarVoiceCommand.Next
            in PREV_EXACT -> return CarVoiceCommand.Previous
            in PAUSE_EXACT -> return CarVoiceCommand.Pause
            in RESUME_EXACT -> return CarVoiceCommand.Resume
            in LIKE_EXACT -> return CarVoiceCommand.Like
            in SHUFFLE_EXACT -> return CarVoiceCommand.ToggleShuffle
            in RADIO_EXACT -> return CarVoiceCommand.StartRadio
            in DOWNLOAD_EXACT -> return CarVoiceCommand.DownloadCurrent
        }

        for (prefix in PLAYLIST_PREFIXES) {
            if (bodyNorm.startsWith(prefix)) {
                val target = bodyNorm.removePrefix(prefix).trim()
                if (target.isNotBlank()) {
                    return CarVoiceCommand.PlayPlaylist(query = target, hadWakeWord = hadWake)
                }
            }
        }
        for (prefix in ALBUM_PREFIXES) {
            if (bodyNorm.startsWith(prefix)) {
                val target = bodyNorm.removePrefix(prefix).trim()
                if (target.isNotBlank()) {
                    return CarVoiceCommand.PlayAlbum(query = target, hadWakeWord = hadWake)
                }
            }
        }

        var working = bodyNorm
        var playNext = false
        for (prefix in PLAY_NEXT_PREFIXES) {
            if (working.startsWith(prefix)) {
                working = working.removePrefix(prefix).trim()
                playNext = true
                break
            }
        }
        if (!playNext) {
            for (prefix in PLAY_PREFIXES) {
                if (working.startsWith(prefix)) {
                    working = working.removePrefix(prefix).trim()
                    break
                }
            }
        }

        var preferOnline = false
        for (mod in YOUTUBE_MODIFIERS) {
            if (working.contains(mod)) {
                preferOnline = true
                working = working.replace(mod, " ").trim()
            }
        }
        var offlineOnly = false
        for (mod in OFFLINE_MODIFIERS) {
            if (working.contains(mod)) {
                offlineOnly = true
                working = working.replace(mod, " ").trim()
            }
        }
        if (preferOnline && offlineOnly) {
            offlineOnly = false
        }

        // Remove conectores PT/EN ("Creep do Radiohead" -> "Creep Radiohead") para melhorar busca offline + YouTube.
        val cleanedQuery =
            CONNECTOR_REGEX
                .replace(working, " ")
                .replace(MULTI_SPACE, " ")
                .trim()
        if (cleanedQuery.isBlank()) return null

        return CarVoiceCommand.PlayQuery(
            query = cleanedQuery,
            preferOnline = preferOnline,
            offlineOnly = offlineOnly,
            playNext = playNext,
            hadWakeWord = hadWake,
        )
    }

    /**
     * Pontua quão bem uma faixa local/baixada casa com uma busca por voz multi-palavra
     * (ex.: query "creep radiohead" contra title="Creep", artist="Radiohead").
     * Retorna 0 se não casar.
     */
    fun matchDownloadedScore(
        query: String,
        title: String,
        artist: String,
        album: String = "",
        codec: String? = null,
    ): Int {
        val qNorm = normalize(query)
        if (qNorm.isBlank()) return 0
        val qTokens = qNorm.split(' ').filter { it.length >= 2 || qNorm.length <= 2 }
        if (qTokens.isEmpty()) return 0

        val titleNorm = normalize(title)
        val artistNorm = normalize(artist)
        val albumNorm = normalize(album)
        val haystack = "$titleNorm $artistNorm $albumNorm".trim()

        val allTokensMatch = qTokens.all { token -> haystack.contains(token) }
        if (!allTokensMatch) return 0

        var score = 100
        if (titleNorm == qNorm) score += 200
        else if (titleNorm.startsWith(qNorm)) score += 120
        else if (titleNorm.contains(qNorm)) score += 90

        val titleTokenHits = qTokens.count { titleNorm.contains(it) }
        val artistTokenHits = qTokens.count { artistNorm.contains(it) }
        score += titleTokenHits * 25 + artistTokenHits * 20

        if (artistNorm == qNorm) score += 60
        if (codec.equals("flac", ignoreCase = true)) score += 15
        else if (codec.equals("mp3", ignoreCase = true)) score += 5

        return score
    }

    private val SENTRA_PHONETIC_ALIASES = listOf("sentra", "centra", "centro", "senta", "sintra", "sem tra")

    private fun stripWakeWord(normFull: String, normWake: String): Pair<Boolean, String> {
        if (normWake.isBlank()) return false to normFull
        val wakeVariants =
            if (normWake == "sentra") {
                SENTRA_PHONETIC_ALIASES
            } else {
                listOf(normWake)
            }
        val candidates = buildList {
            wakeVariants.forEach { variant ->
                add(variant)
                WAKE_GREETINGS.forEach { g -> add("$g $variant") }
            }
            if ("zero" !in wakeVariants) {
                add("zero")
                WAKE_GREETINGS.forEach { g -> add("$g zero") }
            }
        }
        for (cand in candidates) {
            if (normFull == cand) return true to ""
            if (normFull.startsWith("$cand ")) {
                return true to normFull.removePrefix("$cand ").trim()
            }
        }
        return false to normFull
    }

    internal fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val noDiacritics = DIACRITICS.replace(decomposed, "")
        return NON_ALNUM.replace(noDiacritics, " ").replace(MULTI_SPACE, " ").trim()
    }
}
