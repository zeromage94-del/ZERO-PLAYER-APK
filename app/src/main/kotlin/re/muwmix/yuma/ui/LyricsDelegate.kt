package re.muwmix.yuma.ui

import kotlinx.coroutines.flow.first
import timber.log.Timber
import re.muwmix.yuma.ai.AiServiceException
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import re.muwmix.yuma.lyrics.parsing.LrcParser
import re.muwmix.yuma.lyrics.model.LyricsEntry
import re.muwmix.yuma.lyrics.LyricsHelper
import re.muwmix.yuma.lyrics.language.LyricsRomanizationPreferences
import re.muwmix.yuma.lyrics.language.LyricsTranslationUseCase
import re.muwmix.yuma.lyrics.language.Romanizer
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.repository.LyricsRepository
import re.muwmix.yuma.ui.state.PlayerUiState
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class ParsedLyricsState(
    val trackId: String = "",
    val rawLyrics: String? = null,
    val entries: List<LyricsEntry> = emptyList(),
    val writers: List<String> = emptyList(),
    val isSynced: Boolean = false,
    val isTtmlFormat: Boolean = false,
    val isParsing: Boolean = false,
)

class LyricsDelegate(
    private val coroutineScope: CoroutineScope,
    private val lyricsHelper: LyricsHelper,
    private val lyricsRepository: LyricsRepository,
    private val lyricsTranslationUseCase: LyricsTranslationUseCase,
    private val playerConnectionProvider: () -> PlayerConnection?,
    private val audioPlayerProvider: () -> Player?,
    private val uiState: StateFlow<PlayerUiState>,
    private val updateUiState: ((PlayerUiState) -> PlayerUiState) -> Unit,
    private val playbackProgressProvider: () -> Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private var lyricsJob: Job? = null
    private var romanizationJob: Job? = null
    private var translationJob: Job? = null
    private val lyricsFetchGeneration = AtomicLong(0)

    private val _parsedLyrics = MutableStateFlow(ParsedLyricsState())
    val parsedLyrics: StateFlow<ParsedLyricsState> = _parsedLyrics.asStateFlow()

    val currentGeneration: Long
        get() = lyricsFetchGeneration.get()

    fun onTrackChanged(trackId: String) {
        if (_parsedLyrics.value.trackId != trackId) {
            translationJob?.cancel()
            translationJob = null
            _parsedLyrics.value = ParsedLyricsState(trackId = trackId)
            updateUiState {
                if (it.isAiTranslating || it.isStandardTranslating || it.isAiRefining || it.aiTranslationError != null) {
                    it.copy(
                        isAiTranslating = false,
                        isAiRefining = false,
                        isStandardTranslating = false,
                        aiTranslationError = null,
                    )
                } else {
                    it
                }
            }
        }
    }

    fun cancelJobs() {
        lyricsFetchGeneration.incrementAndGet()
        lyricsJob?.cancel()
        romanizationJob?.cancel()
        translationJob?.cancel()
        translationJob = null
    }

    fun resetLyrics() {
        cancelJobs()
        _parsedLyrics.value = ParsedLyricsState()
        updateUiState {
            it.copy(
                lyricsList = emptyList(),
                isSynced = false,
                currentLineIndex = -1,
                lyricsError = null,
                isLoadingLyrics = false,
                isAiTranslating = false,
                isStandardTranslating = false,
                aiTranslationError = null,
            )
        }
    }

    fun deleteLyricsCache() {
        _parsedLyrics.value = ParsedLyricsState(trackId = uiState.value.trackUrl)
        updateUiState {
            it.copy(lyricsList = emptyList(), currentLineIndex = -1, lyricsError = null)
        }
    }

    fun findCurrentLineIndex(lyricsList: List<LyricsEntry>, progressMs: Long, syncOffset: Int): Int {
        val adjustedProgressMs = (progressMs + syncOffset).coerceAtLeast(0L)
        return LrcParser.findCurrentLineIndex(lyricsList, adjustedProgressMs, 300L)
    }

    fun updateLyricsProgress(progressMs: Long) {
        val state = uiState.value
        if (state.lyricsList.isEmpty() || !state.isLyricsVisible) return

        if (!state.isSynced || state.lyricsList.all { it.time == -1L }) {
            if (state.currentLineIndex != -1) {
                updateUiState { it.copy(currentLineIndex = -1) }
            }
            return
        }

        val targetIndex = findCurrentLineIndex(state.lyricsList, progressMs, state.effectiveLyricsOffset)

        if (targetIndex != state.currentLineIndex) {
            updateUiState { it.copy(currentLineIndex = targetIndex) }
        }
    }

    suspend fun onCurrentLyricsUpdated(
        cached: LyricsEntity?,
        audioPlayer: Player?,
        playbackProgressMs: Long,
        expectedMediaId: String = uiState.value.trackUrl,
        generation: Long = lyricsFetchGeneration.get(),
    ) {
        if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != expectedMediaId) return
        if (cached != null && cached.id.isNotEmpty() && cached.id != expectedMediaId) return

        if (cached == null || cached.lyrics == LYRICS_NOT_FOUND || cached.lyrics.isBlank()) {
            _parsedLyrics.value = ParsedLyricsState(
                trackId = expectedMediaId,
                rawLyrics = cached?.lyrics,
                isParsing = false,
            )
            updateUiState { current ->
                if (generation != lyricsFetchGeneration.get() || current.trackUrl != expectedMediaId) return@updateUiState current
                current.copy(
                    lyricsList = emptyList(),
                    isSynced = false,
                    isLoadingLyrics = false,
                    lyricsError = if (cached?.lyrics == LYRICS_NOT_FOUND) "lyrics_not_found" else null,
                    currentLineIndex = -1,
                )
            }
            return
        }

        val raw = cached.lyrics
        val alreadyParsed = _parsedLyrics.value.let {
            it.trackId == expectedMediaId && it.rawLyrics == raw && !it.isParsing
        }
        if (!alreadyParsed) {
            _parsedLyrics.value = if (_parsedLyrics.value.trackId == expectedMediaId) {
                _parsedLyrics.value.copy(isParsing = true)
            } else {
                ParsedLyricsState(trackId = expectedMediaId, isParsing = true)
            }
        }

        val durationMs = audioPlayer?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val (parsedLines, parsedState) =
            withContext(defaultDispatcher) {
                val lines = parseLyrics(raw, durationMs)
                val state = if (alreadyParsed) {
                    _parsedLyrics.value
                } else {
                    val isTtmlFormat = LrcParser.isTtml(raw)
                    val isLineSynced = LrcParser.isLineSyncedLrc(raw)
                    val entries = when {
                        isTtmlFormat -> LrcParser.parseTtml(raw)
                        isLineSynced -> LrcParser.parseLyrics(raw)
                        else -> LrcParser.parsePlainLyrics(raw)
                    }
                    val writers = LrcParser.parseSongwriters(raw)
                    ParsedLyricsState(
                        trackId = expectedMediaId,
                        rawLyrics = raw,
                        entries = entries,
                        writers = writers,
                        isSynced = isLineSynced || isTtmlFormat,
                        isTtmlFormat = isTtmlFormat,
                        isParsing = false,
                    )
                }
                lines to state
            }
        if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != expectedMediaId) return

        if (!alreadyParsed) {
            _parsedLyrics.value = parsedState
        }

        val isSynced = parsedLines.any { line -> line.time > 0 }
        startRomanizationJob(parsedLines, generation)
        updateUiState { current ->
            if (generation != lyricsFetchGeneration.get() || current.trackUrl != expectedMediaId) return@updateUiState current
            val targetIndex = if (isSynced) {
                findCurrentLineIndex(parsedLines, playbackProgressMs, current.effectiveLyricsOffset)
            } else {
                -1
            }
            current.copy(
                lyricsList = parsedLines,
                isSynced = isSynced,
                isLoadingLyrics = false,
                lyricsError = if (parsedLines.isEmpty()) "lyrics_not_found" else null,
                currentLineIndex = targetIndex,
            )
        }

        // Letra remota salva de OUTRA versão (ex.: 3:44 numa faixa de 4:58 termina antes e aparece
        // "toda lida"): busca uma que bata com a duração, uma vez por faixa, mantendo esta na tela.
        // Na troca de faixa o player ainda não sabe a duração: usa a dos metadados da faixa.
        val trackDurationSec = (durationMs / 1000).toInt().takeIf { it > 0 }
            ?: playerConnectionProvider()?.mediaMetadata?.value?.takeIf { it.id == expectedMediaId }?.duration
            ?: 0
        // Tradução por IA herda os tempos da letra base: se a base era de outra versão, também está errada.
        if (cached.source in OTHER_VERSION_CHECKED_SOURCES && trackDurationSec > 0 &&
            !LrcParser.matchesTrackDuration(raw, trackDurationSec) &&
            otherVersionRechecked.add(expectedMediaId)
        ) {
            Timber.tag("LyricsDelegate").i("Letra salva é de outra versão (faixa %d s); buscando de novo", trackDurationSec)
            fetchLyrics(replacingOtherVersion = true)
        } else if (lyricsJob?.isActive != true && !isSynced && cached.source in PLAIN_UPGRADE_SOURCES &&
            plainUpgradeChecked.add(expectedMediaId)
        ) {
            // Letra salva sem tempos (tag do FLAC ou provedor só com texto): a tela mostra todas as linhas
            // acesas, como se já tivessem sido lidas. Procura uma sincronizada uma vez por faixa; a sem
            // tempos só é trocada se vier uma com tempos.
            Timber.tag("LyricsDelegate").i("Letra salva sem tempos; procurando uma sincronizada")
            fetchLyrics(replacingOtherVersion = true, onlySynced = true)
        } else if (lyricsJob?.isActive != true && isSynced && cached.source in WORD_UPGRADE_SOURCES &&
            !LrcParser.hasWordSyncedLyrics(raw) &&
            wordUpgradeChecked.add(expectedMediaId)
        ) {
            // Letra salva (arquivo local ou remota por linha, ex.: LrcLib de download FLAC) só com
            // tempos por linha: procura uma palavra por palavra (YouLyPlus/Unison) uma vez por faixa,
            // mantendo a atual na tela caso não exista versão palavra por palavra.
            Timber.tag("LyricsDelegate").i("Letra salva só por linha (%s); procurando palavra por palavra", cached.source)
            fetchLyrics(replacingOtherVersion = true, onlyWordSynced = true)
        }
    }

    fun prepareLyricsEditText() {
        val trackId = uiState.value.trackUrl
        if (trackId.isEmpty()) return
        coroutineScope.launch(ioDispatcher) {
            val cached = lyricsRepository.getLyricsById(trackId)
            var rawText = cached?.lyrics?.takeUnless { it == LYRICS_NOT_FOUND } ?: ""
            if (rawText.isBlank()) {
                rawText = serializeFallbackLyrics(uiState.value.lyricsList)
            }
            withContext(Dispatchers.Main) {
                updateUiState { it.copy(lyricsEditText = rawText) }
            }
        }
    }

    private fun serializeFallbackLyrics(lines: List<LyricsEntry>): String {
        val nonEmpty = lines.filter { !it.isInstrumental && it.text.isNotBlank() }
        if (nonEmpty.isEmpty()) return ""
        val hasTimedLines = nonEmpty.any { it.time >= 0L }
        return if (hasTimedLines) {
            nonEmpty
                .filter { it.time >= 0L }
                .joinToString("\n") { line ->
                    val min = line.time / 60000
                    val sec = (line.time % 60000) / 1000
                    val ms = (line.time % 1000) / 10
                    String.format(Locale.US, "[%02d:%02d.%02d] %s", min, sec, ms, line.text)
                }
        } else {
            nonEmpty.joinToString("\n") { it.text.trim() }
        }
    }

    private fun buildParsedState(
        trackId: String,
        raw: String,
    ): ParsedLyricsState {
        val normalized = LrcParser.normalizeLyricsText(raw)
        val isTtmlFormat = LrcParser.isTtml(normalized)
        val isLineSynced = LrcParser.isLineSyncedLrc(normalized)
        val entries = when {
            isTtmlFormat -> LrcParser.parseTtml(normalized)
            isLineSynced -> LrcParser.parseLyrics(normalized)
            else -> LrcParser.parsePlainLyrics(normalized)
        }
        val writers = LrcParser.parseSongwriters(normalized)
        return ParsedLyricsState(
            trackId = trackId,
            rawLyrics = raw,
            entries = entries,
            writers = writers,
            isSynced = isLineSynced || isTtmlFormat,
            isTtmlFormat = isTtmlFormat,
            isParsing = false,
        )
    }

    fun saveLyrics(text: String) {
        val connection = playerConnectionProvider() ?: return
        val metadata = connection.mediaMetadata.value ?: return
        val trackId = metadata.id
        if (trackId.isEmpty()) return
        val durationMs = audioPlayerProvider()?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        coroutineScope.launch(ioDispatcher) {
            lyricsRepository.replaceLyrics(
                id = trackId,
                lyrics = text,
                source = LyricsEntity.Source.USER_EDIT.value
            )
            val parsedLines = parseLyrics(text, durationMs)
            startRomanizationJob(parsedLines, lyricsFetchGeneration.get())
            withContext(Dispatchers.Main) {
                updateUiState { it.copy(lyricsList = parsedLines, isSynced = parsedLines.any { line -> line.time > 0 }) }
            }
        }
    }

    fun translateLyrics(langCode: String, useAi: Boolean) {
        val connection = playerConnectionProvider() ?: return
        val metadata = connection.mediaMetadata.value ?: return
        val trackId = metadata.id
        if (trackId.isEmpty()) return
        val durationMs = audioPlayerProvider()?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val generation = lyricsFetchGeneration.get()

        translationJob?.cancel()
        translationJob = coroutineScope.launch(ioDispatcher) {
            withContext(Dispatchers.Main) {
                if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackId) return@withContext
                updateUiState {
                    if (useAi) {
                        it.copy(isAiTranslating = true, isStandardTranslating = false, isAiRefining = false, aiTranslationError = null, aiTranslationFellBack = false)
                    } else {
                        it.copy(isStandardTranslating = true, isAiTranslating = false, isAiRefining = false, aiTranslationError = null, aiTranslationFellBack = false)
                    }
                }
            }
            // Última tradução parcial mostrada; ainda não foi salva.
            var shownPartial: String? = null
            try {
                val cached = lyricsRepository.getLyricsById(trackId)
                var rawText = cached?.lyrics?.takeUnless { it == LYRICS_NOT_FOUND } ?: ""
                if (rawText.isBlank()) {
                    rawText = serializeFallbackLyrics(uiState.value.lyricsList)
                }
                if (rawText.isBlank() || rawText == LYRICS_NOT_FOUND) {
                    throw IllegalStateException("Lyrics are empty")
                }

                var fellBack = false
                val translatedLyrics = if (useAi) {
                    try {
                        lyricsTranslationUseCase.translateAi(rawText, langCode, trackId) { partial ->
                            if (shownPartial == null) lyricsTranslationUseCase.enableShowTranslation()
                            shownPartial = partial
                            showTranslatedLyrics(trackId, partial, durationMs, generation) {
                                it.copy(isAiTranslating = false, isAiRefining = true)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (aiError: Exception) {
                        // Se a chave foi recusada (401/403), informa erro claro; em lentidão,
                        // limite grátis (429) ou resposta vazia da IA, faz fallback automático
                        // para o tradutor padrão para a tradução não travar nem falhar.
                        if ((aiError as? AiServiceException)?.isKeyRejected == true) {
                            throw aiError
                        }
                        Timber.tag("LyricsTranslation").w(aiError, "AI translation failed; using the standard translator")
                        try {
                            lyricsTranslationUseCase.translateStandard(rawText, langCode, trackId).also { fellBack = true }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            throw aiError
                        }
                    }
                } else {
                    lyricsTranslationUseCase.translateStandard(rawText, langCode, trackId)
                }

                ensureActive()
                if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackId) return@launch

                lyricsRepository.replaceLyrics(
                    id = trackId,
                    lyrics = translatedLyrics,
                    source = LyricsEntity.Source.AI_TRANSLATION.value,
                )
                lyricsTranslationUseCase.enableShowTranslation()

                showTranslatedLyrics(trackId, translatedLyrics, durationMs, generation) {
                    it.copy(
                        isAiTranslating = false,
                        isStandardTranslating = false,
                        isAiRefining = false,
                        aiTranslationError = null,
                        aiTranslationFellBack = fellBack,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Cota, demora e falta de rede passam: só marca a chave se o OpenRouter a recusou.
                if (useAi && (e as? AiServiceException)?.isKeyRejected == true) {
                    lyricsTranslationUseCase.onAiTranslationFailed()
                }
                if (generation == lyricsFetchGeneration.get() && uiState.value.trackUrl == trackId) {
                    // A letra que já está na tela não some quando a faixa for aberta de novo.
                    shownPartial?.let {
                        lyricsRepository.replaceLyrics(trackId, it, LyricsEntity.Source.AI_TRANSLATION.value)
                    }
                    withContext(Dispatchers.Main) {
                        if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackId) return@withContext
                        updateUiState {
                            it.copy(
                                isAiTranslating = false,
                                isStandardTranslating = false,
                                isAiRefining = false,
                                aiTranslationError = e.localizedMessage ?: e.toString(),
                            )
                        }
                    }
                }
            }
        }
    }

    /** Troca a letra na tela pela traduzida, se a faixa ainda for a mesma, e aplica [markState] ao estado. */
    private suspend fun showTranslatedLyrics(
        trackId: String,
        lyrics: String,
        durationMs: Long,
        generation: Long,
        markState: (PlayerUiState) -> PlayerUiState,
    ) {
        val parsedLines = parseLyrics(lyrics, durationMs)
        val parsedState = buildParsedState(trackId, lyrics)

        currentCoroutineContext().ensureActive()
        if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackId) return

        _parsedLyrics.value = parsedState
        startRomanizationJob(parsedLines, generation)
        withContext(Dispatchers.Main) {
            if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackId) return@withContext
            updateUiState {
                markState(it).copy(
                    lyricsList = parsedLines,
                    isSynced = parsedLines.any { line -> line.time > 0 },
                )
            }
        }
    }

    /** Faixas cuja letra salva era de outra versão e já foram rebuscadas nesta sessão (evita repetir). */
    private val otherVersionRechecked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Faixas com letra salva sem tempos que já procuraram uma sincronizada nesta sessão. */
    private val plainUpgradeChecked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Faixas com letra do arquivo só por linha que já procuraram uma palavra por palavra nesta sessão. */
    private val wordUpgradeChecked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private companion object {
        val OTHER_VERSION_CHECKED_SOURCES = setOf(
            LyricsEntity.Source.REMOTE.value,
            LyricsEntity.Source.AI_TRANSLATION.value,
        )
        val PLAIN_UPGRADE_SOURCES = setOf(
            LyricsEntity.Source.REMOTE.value,
            LyricsEntity.Source.EMBEDDED.value,
        )
        val WORD_UPGRADE_SOURCES = setOf(
            LyricsEntity.Source.EMBEDDED.value,
            LyricsEntity.Source.REMOTE.value,
        )
    }

    fun fetchLyrics(
        force: Boolean = false,
        replacingOtherVersion: Boolean = false,
        onlySynced: Boolean = false,
        onlyWordSynced: Boolean = false,
    ) {
        val currentState = uiState.value
        val trackUrl = currentState.trackUrl
        val title = currentState.title
        val artist = currentState.artist

        if (trackUrl.isEmpty() || title.isEmpty()) return

        if (force) {
            lyricsHelper.clearCache()
        }
        if (!onlySynced && !onlyWordSynced) {
            wordUpgradeChecked.add(trackUrl)
        }

        val generation = lyricsFetchGeneration.incrementAndGet()
        lyricsJob?.cancel()
        romanizationJob?.cancel()

        if (!replacingOtherVersion) {
            updateUiState { it.copy(isLoadingLyrics = true, lyricsError = null) }
        }

        lyricsJob = coroutineScope.launch(ioDispatcher) {
            var success = false
            try {
                val cached = if (force) null else lyricsRepository.getLyricsById(trackUrl)

                if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@launch

                // Letra remota salva de OUTRA versão da faixa (duração não bate): busca de novo; se nada
                // melhor aparecer, a salva continua na tela.
                val cachedOtherVersion = cached != null &&
                    cached.source in OTHER_VERSION_CHECKED_SOURCES &&
                    cached.lyrics != LyricsEntity.LYRICS_NOT_FOUND &&
                    (replacingOtherVersion ||
                        !LrcParser.matchesTrackDuration(cached.lyrics, (currentState.durationMs / 1000).toInt())) ||
                    ((onlySynced || onlyWordSynced) && cached != null && cached.lyrics != LyricsEntity.LYRICS_NOT_FOUND)

                if (cached != null && !cachedOtherVersion) {
                    if (cached.lyrics == LyricsEntity.LYRICS_NOT_FOUND) {
                        withContext(Dispatchers.Main) {
                            if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@withContext
                            updateUiState {
                                it.copy(
                                    lyricsList = emptyList(),
                                    isSynced = false,
                                    currentLineIndex = -1,
                                    isLoadingLyrics = false,
                                    lyricsError = "lyrics_not_found",
                                )
                            }
                        }
                    }
                    success = true
                    return@launch
                }

                val currentMetadata = playerConnectionProvider()?.mediaMetadata?.value
                val metadata = MediaMetadata(
                    id = trackUrl,
                    title = title,
                    artists = listOf(MediaMetadata.Artist(id = null, name = artist)),
                    duration = (currentState.durationMs / 1000).toInt().takeIf { it > 0 }
                        ?: currentMetadata?.takeIf { it.id == trackUrl }?.duration
                        ?: 0,
                    album = currentMetadata?.album
                )

                val rawLyrics = withTimeoutOrNull(15000) {
                    // Procurando uma melhor que a salva: sem isto o cache em memória devolvia a mesma letra.
                    lyricsHelper.getLyrics(metadata, forceRefresh = replacingOtherVersion)
                }

                ensureActive()
                if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@launch

                val notSyncedUpgrade = onlySynced && !rawLyrics.isNullOrBlank() &&
                    rawLyrics != LyricsEntity.LYRICS_NOT_FOUND &&
                    !LrcParser.isLineSyncedLrc(rawLyrics) && !LrcParser.isTtml(rawLyrics)
                val notWordSyncedUpgrade = onlyWordSynced && !rawLyrics.isNullOrBlank() &&
                    rawLyrics != LyricsEntity.LYRICS_NOT_FOUND && !LrcParser.hasWordSyncedLyrics(rawLyrics)
                if (cachedOtherVersion &&
                    (rawLyrics.isNullOrBlank() || rawLyrics == LyricsEntity.LYRICS_NOT_FOUND || notSyncedUpgrade || notWordSyncedUpgrade)
                ) {
                    // Nada melhor: a salva continua na tela (o finally só desliga o carregando).
                    return@launch
                }

                if (!rawLyrics.isNullOrBlank() && rawLyrics != LyricsEntity.LYRICS_NOT_FOUND) {
                    lyricsRepository.replaceLyrics(
                        id = trackUrl,
                        lyrics = rawLyrics,
                        source = LyricsEntity.Source.REMOTE.value
                    )
                    if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@launch
                    success = true
                } else if (rawLyrics == LyricsEntity.LYRICS_NOT_FOUND) {
                    lyricsRepository.replaceLyrics(
                        id = trackUrl,
                        lyrics = LyricsEntity.LYRICS_NOT_FOUND,
                        source = LyricsEntity.Source.REMOTE.value
                    )
                    if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@launch
                    withContext(Dispatchers.Main) {
                        if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@withContext
                        updateUiState {
                            it.copy(
                                lyricsList = emptyList(),
                                isSynced = false,
                                currentLineIndex = -1,
                                isLoadingLyrics = false,
                                lyricsError = "lyrics_not_found",
                            )
                        }
                    }
                } else {
                    // Timeout (null) or offline/network failure (blank): never persist LYRICS_NOT_FOUND.
                    withContext(Dispatchers.Main) {
                        if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@withContext
                        updateUiState {
                            it.copy(
                                lyricsList = emptyList(),
                                isSynced = false,
                                currentLineIndex = -1,
                                isLoadingLyrics = false,
                                lyricsError = "lyrics_error_loading",
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@launch
                withContext(Dispatchers.Main) {
                    if (generation != lyricsFetchGeneration.get() || uiState.value.trackUrl != trackUrl) return@withContext
                    updateUiState {
                        it.copy(
                            lyricsError = "lyrics_error_loading"
                        )
                    }
                }
            } finally {
                if (generation == lyricsFetchGeneration.get() && uiState.value.trackUrl == trackUrl) {
                    withContext(NonCancellable) {
                        withContext(Dispatchers.Main) {
                            if (generation == lyricsFetchGeneration.get() && uiState.value.trackUrl == trackUrl && !success) {
                                updateUiState { it.copy(isLoadingLyrics = false) }
                            }
                        }
                    }
                }
            }
        }
    }

    fun parseLyrics(rawLyrics: String, durationMs: Long): List<LyricsEntry> {
        if (rawLyrics.isBlank() || rawLyrics == LyricsEntity.LYRICS_NOT_FOUND) {
            return emptyList()
        }

        val normalized = LrcParser.normalizeLyricsText(rawLyrics)

        val parsed = when {
            LrcParser.isTtml(normalized) -> {
                LrcParser.parseTtml(normalized, (durationMs / 1000).toInt())
            }
            LrcParser.isLineSyncedLrc(normalized) -> {
                LrcParser.parseLyrics(normalized)
            }
            else -> {
                LrcParser.parsePlainLyrics(normalized)
            }
        }

        return LrcParser.insertInstrumentalBreaks(parsed, durationMs)
    }

    fun refreshLyrics() {
        fetchLyrics(force = true)
    }

    fun setLyricsVisible(isVisible: Boolean) {
        updateUiState {
            val targetIndex = if (!isVisible || !it.isSynced || it.lyricsList.all { line -> line.time == -1L }) {
                -1
            } else {
                findCurrentLineIndex(it.lyricsList, playbackProgressProvider(), it.effectiveLyricsOffset)
            }
            it.copy(isLyricsVisible = isVisible, currentLineIndex = targetIndex)
        }
        if (isVisible && uiState.value.lyricsList.isEmpty()) {
            fetchLyrics()
        }
    }

    fun startRomanizationJob(entries: List<LyricsEntry>, generation: Long = lyricsFetchGeneration.get()) {
        romanizationJob?.cancel()
        if (entries.isEmpty()) return

        val prefs = uiState.value.lyricsRomanizationPrefs ?: LyricsRomanizationPreferences()
        if (!prefs.isEnabled) {
            entries.forEach { it.romanizedTextFlow.value = null }
            return
        }

        romanizationJob = coroutineScope.launch(defaultDispatcher) {
            val dictionary = Romanizer.japaneseDictionary
            val downloads = dictionary?.downloads?.value
            val complete = romanize(entries, prefs, generation)
            // O dicionário de japonês é baixado na primeira letra que precisa dele; quando chega, a letra é refeita.
            if (!complete && dictionary != null) {
                dictionary.downloads.first { it != downloads }
                romanize(entries, prefs, generation)
            }
        }
    }

    /** Devolve false se alguma linha ficou sem romanização. */
    private suspend fun romanize(
        entries: List<LyricsEntry>,
        prefs: LyricsRomanizationPreferences,
        generation: Long,
    ): Boolean {
        var complete = true
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            if (lyricsFetchGeneration.get() != generation) return true

            val provided = Romanizer.providedRomanizedTextForEntry(entry, prefs)
            if (provided != null) {
                entry.romanizedTextFlow.value = provided
                continue
            }

            if (!Romanizer.shouldRomanizeLyricsLine(entry.text, prefs)) {
                entry.romanizedTextFlow.value = null
                continue
            }

            val romanized = Romanizer.romanizeLyricsLine(entry.text, prefs)
            if (romanized == null) complete = false
            if (lyricsFetchGeneration.get() == generation) {
                entry.romanizedTextFlow.value = romanized
            }
        }
        return complete
    }
}
