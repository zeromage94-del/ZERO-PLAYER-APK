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

    data object ShowPlaylists : CarVoiceCommand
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
 * - Suporta palavra de ativação configurável (ex.: "Sentra, tocar Creep do Radiohead", "Sentra tocar playlist Tudão").
 * - Reconhece a palavra de ativação mesmo com ruído/palavras antes dela (comum com música tocando no carro).
 * - Detecta quando o usuário falou apenas a palavra de ativação ("Sentra") para abrir imediatamente o Google Voz.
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
    private val SHOW_PLAYLISTS_EXACT = setOf(
        "playlist",
        "playlists",
        "tocar playlist",
        "toca playlist",
        "abrir playlist",
        "abre playlist",
        "abrir playlists",
        "abre playlists",
        "minhas playlists",
        "ver playlists",
        "mostrar playlists",
        "open playlists",
        "show playlists",
    )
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
        "tocar a minha playlist de ",
        "toca a minha playlist de ",
        "tocar a minha playlist ",
        "toca a minha playlist ",
        "tocar minha playlist de ",
        "toca minha playlist de ",
        "tocar minha playlist ",
        "toca minha playlist ",
        "abrir a minha playlist ",
        "abre a minha playlist ",
        "abrir minha playlist ",
        "abre minha playlist ",
        "colocar a minha playlist ",
        "coloca a minha playlist ",
        "colocar minha playlist ",
        "coloca minha playlist ",
        "botar a minha playlist ",
        "bota a minha playlist ",
        "botar minha playlist ",
        "bota minha playlist ",
        "tocar a playlist de ",
        "toca a playlist de ",
        "tocar a playlist do ",
        "toca a playlist do ",
        "tocar a playlist da ",
        "toca a playlist da ",
        "tocar a playlist ",
        "toca a playlist ",
        "abrir a playlist ",
        "abre a playlist ",
        "colocar a playlist ",
        "coloca a playlist ",
        "botar a playlist ",
        "bota a playlist ",
        "tocar playlist de ",
        "toca playlist de ",
        "tocar playlist do ",
        "toca playlist do ",
        "tocar playlist da ",
        "toca playlist da ",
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
        "a minha playlist ",
        "minha playlist ",
        "play my playlist ",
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

    private val SENTRA_PHONETIC_ALIASES = listOf(
        "sentra",
        "centra",
        "central",
        "centro",
        "senta",
        "sintra",
        "sendra",
        "cintra",
        "sem tra",
        "sem entrar",
    )

    /** Retorna `true` se a frase contém a palavra de ativação (mesmo com palavras de fundo antes). */
    fun containsWakeWord(
        rawText: String,
        wakeWord: String = DEFAULT_WAKE_WORD,
    ): Boolean {
        val normFull = normalize(rawText)
        if (normFull.isBlank()) return false
        val normWake = normalize(wakeWord).ifBlank { normalize(DEFAULT_WAKE_WORD) }
        return stripWakeWord(normFull, normWake).first
    }

    /**
     * Retorna `true` quando o usuário disse apenas a palavra de ativação (ex.: "Sentra", "Ei Sentra")
     * sem ainda dizer o comando — sinal para abrir o Google Voz imediatamente.
     */
    fun isWakeWordOnly(
        rawText: String,
        wakeWord: String = DEFAULT_WAKE_WORD,
    ): Boolean {
        val normFull = normalize(rawText)
        if (normFull.isBlank()) return false
        val normWake = normalize(wakeWord).ifBlank { normalize(DEFAULT_WAKE_WORD) }
        val (hadWake, body) = stripWakeWord(normFull, normWake)
        return hadWake && body.isBlank()
    }

    /**
     * Escolhe o melhor candidato entre as hipóteses retornadas pelo Google Voz / SpeechRecognizer,
     * priorizando comandos estruturados (playlist, álbum, transporte) em vez de apenas o 1º item.
     */
    fun selectBestCandidate(
        candidates: List<String>,
        wakeWord: String = DEFAULT_WAKE_WORD,
        requireWakeWord: Boolean = false,
    ): Pair<String, CarVoiceCommand>? {
        val parsedList =
            candidates
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .mapNotNull { cand ->
                    parse(cand, wakeWord = wakeWord, requireWakeWord = requireWakeWord)?.let { cand to it }
                }.toList()
        if (parsedList.isEmpty()) return null
        return parsedList.firstOrNull { (_, cmd) -> cmd !is CarVoiceCommand.PlayQuery }
            ?: parsedList.first()
    }

    /**
     * Converte um [CarVoiceCommand] já interpretado em uma query limpa (sem palavra de ativação customizada)
     * para ser executada pelo [re.muwmix.yuma.playback.queue.QueueLibraryToggles] e
     * [re.muwmix.yuma.playback.session.MediaLibrarySearchController].
     */
    fun toPlaybackSearchText(command: CarVoiceCommand): String =
        when (command) {
            is CarVoiceCommand.PlayPlaylist -> "tocar playlist ${command.query}"
            is CarVoiceCommand.PlayAlbum -> "tocar album ${command.query}"
            is CarVoiceCommand.PlayQuery ->
                buildString {
                    if (command.playNext) append("colocar na fila ") else append("tocar ")
                    append(command.query)
                    if (command.preferOnline) append(" no youtube")
                    else if (command.offlineOnly) append(" nos downloads")
                }
            else -> ""
        }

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
        val (hadWake, bodyNorm) = stripWakeWord(normFull, normWake, allowMidSentence = requireWakeWord)
        if (requireWakeWord && !hadWake) return null
        if (bodyNorm.isBlank()) return null

        when (bodyNorm) {
            in NEXT_EXACT -> return CarVoiceCommand.Next
            in PREV_EXACT -> return CarVoiceCommand.Previous
            in PAUSE_EXACT -> return CarVoiceCommand.Pause
            in RESUME_EXACT -> return CarVoiceCommand.Resume
            in LIKE_EXACT -> return CarVoiceCommand.Like
            in SHUFFLE_EXACT -> return CarVoiceCommand.ToggleShuffle
            in SHOW_PLAYLISTS_EXACT -> return CarVoiceCommand.ShowPlaylists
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

    private fun stripWakeWord(
        normFull: String,
        normWake: String,
        allowMidSentence: Boolean = true,
    ): Pair<Boolean, String> {
        if (normWake.isBlank()) return false to normFull
        val wakeVariants =
            if (normWake == "sentra") {
                SENTRA_PHONETIC_ALIASES
            } else {
                listOf(normWake)
            }
        val candidates = buildList {
            wakeVariants.forEach { variant ->
                WAKE_GREETINGS.forEach { g -> add("$g $variant") }
                add(variant)
            }
            if ("zero" !in wakeVariants) {
                WAKE_GREETINGS.forEach { g -> add("$g zero") }
                add("zero")
            }
        }
        // 1) Checagem direta no início da frase (caminho mais comum e rápido).
        for (cand in candidates) {
            if (normFull == cand) return true to ""
            if (normFull.startsWith("$cand ")) {
                return true to normFull.removePrefix("$cand ").trim()
            }
        }
        // 2) Checagem no meio da frase apenas quando wake-word é exigida (mãos-livres com música tocando).
        // No botão manual (requireWakeWord = false), evita cortar títulos como "tocar Zero" ou "no centro".
        if (!allowMidSentence) return false to normFull
        val padded = " $normFull "
        for (cand in candidates) {
            val token = " $cand "
            val idx = padded.lastIndexOf(token)
            if (idx >= 0) {
                val after = padded.substring(idx + token.length).trim()
                return true to after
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
