package re.muwmix.yuma.ui

import android.graphics.Color
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.lyrics.parsing.LrcParser
import re.muwmix.yuma.lyrics.LyricsHelper
import re.muwmix.yuma.lyrics.language.LyricsTranslationUseCase
import re.muwmix.yuma.lyrics.model.LyricsEntry
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.repository.LyricsRepository
import re.muwmix.yuma.ui.state.PlayerUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsDelegateTranslationAndOfflineTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var lyricsHelper: LyricsHelper
    private lateinit var lyricsRepository: FakeLyricsRepository
    private lateinit var translationUseCase: FakeLyricsTranslationUseCase
    private lateinit var playerConnection: PlayerConnection
    private lateinit var mediaMetadataFlow: MutableStateFlow<MediaMetadata?>
    private lateinit var uiStateFlow: MutableStateFlow<PlayerUiState>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Color::class)
        every { Color.parseColor(any()) } returns 0
        lyricsHelper = mockk(relaxed = true)
        lyricsRepository = FakeLyricsRepository()
        translationUseCase = FakeLyricsTranslationUseCase()
        mediaMetadataFlow = MutableStateFlow(
            MediaMetadata(
                id = "track_1",
                title = "Song One",
                artists = listOf(MediaMetadata.Artist(id = null, name = "Artist")),
                duration = 180,
            ),
        )
        playerConnection = mockk(relaxed = true) {
            every { mediaMetadata } returns mediaMetadataFlow
        }
        uiStateFlow = MutableStateFlow(
            PlayerUiState(
                trackUrl = "track_1",
                title = "Song One",
                artist = "Artist",
                durationMs = 180_000L,
            ),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkStatic(Color::class)
    }

    private fun createDelegate(scope: kotlinx.coroutines.CoroutineScope): LyricsDelegate =
        LyricsDelegate(
            coroutineScope = scope,
            lyricsHelper = lyricsHelper,
            lyricsRepository = lyricsRepository,
            lyricsTranslationUseCase = translationUseCase,
            playerConnectionProvider = { playerConnection },
            audioPlayerProvider = { null },
            uiState = uiStateFlow,
            updateUiState = { transform -> uiStateFlow.update(transform) },
            playbackProgressProvider = { 0L },
            ioDispatcher = testDispatcher,
            defaultDispatcher = testDispatcher,
        )

    @Test
    fun `fetchLyrics does not persist LYRICS_NOT_FOUND when offline or blank`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        coEvery { lyricsHelper.getLyrics(any(), any(), any()) } returns ""

        delegate.fetchLyrics()
        runCurrent()
        advanceUntilIdle()

        assertTrue("Expected no DB writes on offline/blank, got ${lyricsRepository.saved}", lyricsRepository.saved.isEmpty())
        assertEquals("uiState=${uiStateFlow.value}", "lyrics_error_loading", uiStateFlow.value.lyricsError)
        assertFalse(uiStateFlow.value.isLoadingLyrics)
    }

    @Test
    fun `fetchLyrics does not persist LYRICS_NOT_FOUND when helper times out`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        coEvery { lyricsHelper.getLyrics(any(), any(), any()) } coAnswers {
            delay(20_000L)
            LyricsEntity.LYRICS_NOT_FOUND
        }

        delegate.fetchLyrics()
        advanceTimeBy(16_000L)
        advanceUntilIdle()

        assertTrue("Expected no DB writes on timeout, got ${lyricsRepository.saved}", lyricsRepository.saved.isEmpty())
        assertEquals("lyrics_error_loading", uiStateFlow.value.lyricsError)
    }

    @Test
    fun `fetchLyrics persists LYRICS_NOT_FOUND when provider confirms online not found`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        coEvery { lyricsHelper.getLyrics(any(), any(), any()) } returns LyricsEntity.LYRICS_NOT_FOUND

        delegate.fetchLyrics()
        runCurrent()
        advanceUntilIdle()

        assertEquals(1, lyricsRepository.saved.size)
        assertEquals(Triple("track_1", LyricsEntity.LYRICS_NOT_FOUND, LyricsEntity.Source.REMOTE.value), lyricsRepository.saved.first())
        assertEquals("lyrics_not_found", uiStateFlow.value.lyricsError)
    }

    @Test
    fun `translateLyrics blocks translating LYRICS_NOT_FOUND`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] = LyricsEntity(
            id = "track_1",
            lyrics = LyricsEntity.LYRICS_NOT_FOUND,
        )

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = false)
        runCurrent()
        advanceUntilIdle()

        assertEquals(0, translationUseCase.standardCalls)
        assertTrue(lyricsRepository.saved.isEmpty())
        assertNotNull("uiState=${uiStateFlow.value}", uiStateFlow.value.aiTranslationError)
    }

    @Test
    fun `translateLyrics serializes unsynced fallback lines without fake timestamps and enables showTranslation`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        uiStateFlow.update {
            it.copy(
                lyricsList = listOf(
                    LyricsEntry(time = -1L, text = "First plain line"),
                    LyricsEntry(time = -1L, text = "Second plain line"),
                ),
            )
        }
        translationUseCase.onTranslateStandard = { raw, _, _ ->
            assertEquals("First plain line\nSecond plain line", raw)
            assertFalse(raw.contains("[00:00.00]"))
            "First plain line\n[tr] Primeira linha\nSecond plain line\n[tr] Segunda linha"
        }

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = false)
        runCurrent()
        advanceUntilIdle()

        assertEquals(1, translationUseCase.standardCalls)
        assertEquals(1, translationUseCase.enableShowTranslationCalls)
        assertEquals(1, lyricsRepository.saved.size)
        assertEquals(
            Triple(
                "track_1",
                "First plain line\n[tr] Primeira linha\nSecond plain line\n[tr] Segunda linha",
                LyricsEntity.Source.AI_TRANSLATION.value,
            ),
            lyricsRepository.saved.first(),
        )
        assertEquals(2, uiStateFlow.value.lyricsList.size)
        assertEquals("Primeira linha", uiStateFlow.value.lyricsList[0].providerTranslationText)
    }

    @Test
    fun `translateLyrics cancels previous translation on track change and never overwrites new track`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()

        lyricsRepository.stored["track_1"] = LyricsEntity(
            id = "track_1",
            lyrics = "[00:01.00] Track one lyric",
        )
        translationUseCase.onTranslateAi = { _, _ ->
            started.complete(Unit)
            gate.await()
            "[00:01.00] Track one lyric\n[00:01.00] Letra da faixa um"
        }

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = true)
        started.await()
        assertTrue(uiStateFlow.value.isAiTranslating)

        // Switch to track 2 while translation for track 1 is still in flight
        mediaMetadataFlow.value = MediaMetadata(
            id = "track_2",
            title = "Song Two",
            artists = listOf(MediaMetadata.Artist(id = null, name = "Artist")),
            duration = 200,
        )
        uiStateFlow.update { it.copy(trackUrl = "track_2", title = "Song Two") }
        delegate.cancelJobs()
        delegate.onTrackChanged("track_2")
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(lyricsRepository.saved.isEmpty())
        assertFalse(uiStateFlow.value.isAiTranslating)
        assertEquals("track_2", delegate.parsedLyrics.value.trackId)
    }

    @Test
    fun `translateLyrics falls back to standard translator when AI hits transient timeout`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] = LyricsEntity(
            id = "track_1",
            lyrics = "[00:01.00] Hello world",
        )
        translationUseCase.onTranslateAi = { _, _ ->
            throw re.muwmix.yuma.ai.AiServiceException("timeout", status = 408)
        }
        translationUseCase.onTranslateStandard = { _, _, _ ->
            "[00:01.00] Hello world\n[00:01.00] Olá mundo"
        }

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = true)
        runCurrent()
        advanceUntilIdle()

        assertEquals(1, translationUseCase.aiCalls)
        assertEquals(1, translationUseCase.standardCalls)
        assertEquals(null, uiStateFlow.value.aiTranslationError)
        assertEquals("Olá mundo", uiStateFlow.value.lyricsList.first().providerTranslationText)
    }

    @Test
    fun `translateLyrics does not hide rejected API key error behind fallback`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] = LyricsEntity(
            id = "track_1",
            lyrics = "[00:01.00] Hello world",
        )
        translationUseCase.onTranslateAi = { _, _ ->
            throw re.muwmix.yuma.ai.AiServiceException("Unauthorized", status = 401)
        }

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = true)
        runCurrent()
        advanceUntilIdle()

        assertEquals(1, translationUseCase.aiCalls)
        assertEquals(0, translationUseCase.standardCalls)
        assertNotNull(uiStateFlow.value.aiTranslationError)
    }

    @Test
    fun `translateLyrics shows the partial translation at once and saves only the final one`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        val gate = CompletableDeferred<Unit>()
        lyricsRepository.stored["track_1"] = LyricsEntity(id = "track_1", lyrics = "[00:01.00] Hello world")
        translationUseCase.partials = listOf("[00:01.00] Hello world\n[00:01.00] Oi mundo")
        translationUseCase.onTranslateAi = { _, _ ->
            gate.await()
            "[00:01.00] Hello world\n[00:01.00] Olá, mundo"
        }

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = true)
        runCurrent()

        assertEquals("Oi mundo", uiStateFlow.value.lyricsList.first().providerTranslationText)
        assertFalse(uiStateFlow.value.isAiTranslating)
        assertTrue(uiStateFlow.value.isAiRefining)
        assertEquals(1, translationUseCase.enableShowTranslationCalls)
        assertTrue(lyricsRepository.saved.isEmpty())

        gate.complete(Unit)
        runCurrent()

        assertEquals("Olá, mundo", uiStateFlow.value.lyricsList.first().providerTranslationText)
        assertFalse(uiStateFlow.value.isAiRefining)
        assertEquals(1, lyricsRepository.saved.size)
    }

    @Test
    fun `translateLyrics keeps the shown partial when the key is rejected afterwards`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] = LyricsEntity(id = "track_1", lyrics = "[00:01.00] Hello world")
        val partial = "[00:01.00] Hello world\n[00:01.00] Oi mundo"
        translationUseCase.partials = listOf(partial)
        translationUseCase.onTranslateAi = { _, _ ->
            throw re.muwmix.yuma.ai.AiServiceException("Unauthorized", status = 401)
        }

        delegate.translateLyrics(langCode = "PORTUGUESE", useAi = true)
        runCurrent()

        assertNotNull(uiStateFlow.value.aiTranslationError)
        assertFalse(uiStateFlow.value.isAiRefining)
        assertEquals(partial, lyricsRepository.stored["track_1"]?.lyrics)
    }

    @Test
    fun `line synced embedded lyrics are replaced by word synced lyrics`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] =
            LyricsEntity(id = "track_1", lyrics = LINE_SYNCED_LRC, source = LyricsEntity.Source.EMBEDDED.value)
        coEvery { lyricsHelper.getLyrics(any(), any(), any()) } returns WORD_SYNCED_TTML

        delegate.fetchLyrics(replacingOtherVersion = true, onlyWordSynced = true)
        runCurrent()
        advanceUntilIdle()

        assertEquals(WORD_SYNCED_TTML, lyricsRepository.stored["track_1"]?.lyrics)
        assertEquals(LyricsEntity.Source.REMOTE.value, lyricsRepository.stored["track_1"]?.source)
    }

    @Test
    fun `line synced remote lyrics from LrcLib are upgraded to word synced lyrics`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        val cached = LyricsEntity(id = "track_1", lyrics = LINE_SYNCED_LRC, source = LyricsEntity.Source.REMOTE.value)
        lyricsRepository.stored["track_1"] = cached
        coEvery { lyricsHelper.getLyrics(any(), any(), true) } returns WORD_SYNCED_TTML

        delegate.onCurrentLyricsUpdated(
            cached = cached,
            audioPlayer = null,
            playbackProgressMs = 0L,
            expectedMediaId = "track_1",
            generation = delegate.currentGeneration,
        )
        runCurrent()
        advanceUntilIdle()

        assertEquals(WORD_SYNCED_TTML, lyricsRepository.stored["track_1"]?.lyrics)
        assertEquals(LyricsEntity.Source.REMOTE.value, lyricsRepository.stored["track_1"]?.source)
    }

    @Test
    fun `saved plain lyrics are replaced by synced ones with a fresh search`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] =
            LyricsEntity(id = "track_1", lyrics = "Linha um\nLinha dois", source = LyricsEntity.Source.REMOTE.value)
        // Sem forceRefresh vem do cache em memória, que guarda a mesma letra sem tempos.
        coEvery { lyricsHelper.getLyrics(any(), any(), false) } returns "Linha um\nLinha dois"
        coEvery { lyricsHelper.getLyrics(any(), any(), true) } returns LINE_SYNCED_LRC

        delegate.fetchLyrics(replacingOtherVersion = true, onlySynced = true)
        runCurrent()
        advanceUntilIdle()

        assertEquals(LINE_SYNCED_LRC, lyricsRepository.stored["track_1"]?.lyrics)
    }

    @Test
    fun `line synced embedded lyrics stay when only line synced lyrics are found`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] =
            LyricsEntity(id = "track_1", lyrics = LINE_SYNCED_LRC, source = LyricsEntity.Source.EMBEDDED.value)
        coEvery { lyricsHelper.getLyrics(any(), any(), any()) } returns "[00:01.00] Outra letra\n[00:03.00] So por linha"

        delegate.fetchLyrics(replacingOtherVersion = true, onlyWordSynced = true)
        runCurrent()
        advanceUntilIdle()

        assertTrue("Expected no DB writes, got ${lyricsRepository.saved}", lyricsRepository.saved.isEmpty())
        assertEquals(LyricsEntity.Source.EMBEDDED.value, lyricsRepository.stored["track_1"]?.source)
    }

    @Test
    fun `line synced embedded lyrics stay when providers find nothing`() = runTest(testDispatcher) {
        val delegate = createDelegate(backgroundScope)
        lyricsRepository.stored["track_1"] =
            LyricsEntity(id = "track_1", lyrics = LINE_SYNCED_LRC, source = LyricsEntity.Source.EMBEDDED.value)
        coEvery { lyricsHelper.getLyrics(any(), any(), any()) } returns LyricsEntity.LYRICS_NOT_FOUND

        delegate.fetchLyrics(replacingOtherVersion = true, onlyWordSynced = true)
        runCurrent()
        advanceUntilIdle()

        assertTrue("Expected no DB writes, got ${lyricsRepository.saved}", lyricsRepository.saved.isEmpty())
        assertEquals(LINE_SYNCED_LRC, lyricsRepository.stored["track_1"]?.lyrics)
    }

    @Test
    fun `word sync detection tells line synced lrc from word synced ttml`() {
        assertFalse(LrcParser.hasWordSyncedLyrics(LINE_SYNCED_LRC))
        assertTrue(LrcParser.hasWordSyncedLyrics(WORD_SYNCED_TTML))
    }

    private companion object {
        const val LINE_SYNCED_LRC = "[00:01.00] Primeira linha\n[00:03.00] Segunda linha"
        const val WORD_SYNCED_TTML =
            "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div>" +
                "<p begin=\"1.000\" end=\"3.000\"><span begin=\"1.000\" end=\"2.000\">Primeira</span> " +
                "<span begin=\"2.000\" end=\"3.000\">linha</span></p></div></body></tt>"
    }

    private class FakeLyricsRepository : LyricsRepository {
        val stored = mutableMapOf<String, LyricsEntity>()
        val saved = mutableListOf<Triple<String, String, String>>()

        override suspend fun getLyricsById(id: String): LyricsEntity? = stored[id]

        override suspend fun replaceLyrics(id: String, lyrics: String, source: String) {
            saved.add(Triple(id, lyrics, source))
            stored[id] = LyricsEntity(id = id, lyrics = lyrics, source = source)
        }
    }

    private class FakeLyricsTranslationUseCase : LyricsTranslationUseCase {
        var standardCalls = 0
        var aiCalls = 0
        var enableShowTranslationCalls = 0
        var onTranslateAi: suspend (String, String) -> String = { lyrics, _ -> lyrics }
        var partials: List<String> = emptyList()
        var onTranslateStandard: suspend (String, String, String?) -> String = { lyrics, _, _ -> lyrics }

        override suspend fun translateAi(
            lyrics: String,
            targetLanguage: String,
            trackId: String?,
            onPartial: suspend (String) -> Unit,
        ): String {
            aiCalls++
            partials.forEach { onPartial(it) }
            return onTranslateAi(lyrics, targetLanguage)
        }

        override suspend fun onAiTranslationFailed() = Unit

        override suspend fun translateStandard(lyrics: String, targetLanguage: String, trackId: String?): String {
            standardCalls++
            return onTranslateStandard(lyrics, targetLanguage, trackId)
        }

        override suspend fun enableShowTranslation() {
            enableShowTranslationCalls++
        }
    }
}
