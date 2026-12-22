package re.muwmix.yuma.library

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import re.muwmix.yuma.ai.AiIntegrationSettingsViewModel
import re.muwmix.yuma.ai.AiServiceConfig
import re.muwmix.yuma.ai.AiTextService
import re.muwmix.yuma.ai.OpenRouterCredentialStore
import re.muwmix.yuma.ai.readAiConfig
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.repository.LibraryTopMixRepository
import re.muwmix.yuma.utils.dataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshLibraryTopMixesAndAiSettingsTest {
    private val context: Context = mockk(relaxed = true)
    private val repository: LibraryTopMixRepository = mockk(relaxed = true)
    private val store = InMemoryPreferences()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkStatic("re.muwmix.yuma.utils.DataStoreKt")
        mockkStatic("re.muwmix.yuma.ai.OpenRouterCredentialStoreKt")
        mockkObject(AiTextService, YouTube)
        every { context.dataStore } returns store
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun sampleSongs(count: Int = 10): List<Song> =
        (1..count).map { idx ->
            Song(
                song = SongEntity(
                    id = "dQw4w9WgX%02d".format(idx),
                    title = "Song $idx",
                    duration = 200,
                    isLocal = false,
                ),
                artists = listOf(ArtistEntity(id = "art_${idx % 2}", name = "Artist ${idx % 2}")),
            )
        }

    @Test
    fun `RefreshLibraryTopMixesUseCase uses Room metadata without YouTube search and parses JSON with think block`() = runBlocking {
        val songs = sampleSongs(10)
        coEvery { context.readAiConfig() } returns AiServiceConfig(apiKey = "sk-or-test", model = "openrouter/free")
        coEvery { repository.recentSongsForTopMixes(any()) } returns songs
        coEvery { repository.librarySongsForTopMixes(any()) } returns emptyList()
        coEvery {
            AiTextService.complete(
                config = any(),
                systemPrompt = any(),
                userPrompt = any(),
                temperature = any(),
                maxTokens = any(),
                jsonMode = true,
                task = any(),
                attemptTimeoutMs = any(),
            )
        } returns """
            <think>Organizing the user's recent tracks into a mix.</think>
            ```json
            {"mixes":[{"title":"Chill Vibes","description":"Relaxing favorites from recent plays","songIds":[1,2,3]}]}
            ```
        """.trimIndent()

        val savedMixes = slot<List<GeneratedLibraryTopMix>>()
        coEvery { repository.replaceTopMixes(capture(savedMixes)) } returns Unit

        val useCase = RefreshLibraryTopMixesUseCase(context, repository)
        val result = useCase()

        assertEquals(RefreshLibraryTopMixesResult.Success, result)
        assertEquals(1, savedMixes.captured.size)
        assertTrue(savedMixes.captured[0].title.contains("Mix", ignoreCase = true))
        assertEquals(3, savedMixes.captured[0].tracks.size)
        // Must reuse known 11-char Room YouTube IDs without spamming YouTube.search
        coVerify(exactly = 0) { YouTube.search(any(), any(), any()) }
    }

    @Test
    fun `RefreshLibraryTopMixesUseCase falls back to local DailyMixBuilder when AI is not configured`() = runBlocking {
        val songs = sampleSongs(12)
        coEvery { context.readAiConfig() } returns AiServiceConfig(apiKey = "", model = "openrouter/free")
        coEvery { repository.recentSongsForTopMixes(any()) } returns songs
        coEvery { repository.librarySongsForTopMixes(any()) } returns emptyList()

        val savedMixes = slot<List<GeneratedLibraryTopMix>>()
        coEvery { repository.replaceTopMixes(capture(savedMixes)) } returns Unit

        val useCase = RefreshLibraryTopMixesUseCase(context, repository)
        val result = useCase()

        assertEquals(RefreshLibraryTopMixesResult.Success, result)
        assertTrue(savedMixes.captured.isNotEmpty())
    }

    /** Biblioteca de quem ouviu pouca coisa: 40 artistas com 3 músicas cada. */
    private fun librarySongs(): List<Song> =
        (0 until 120).map { idx ->
            Song(
                song = SongEntity(id = "lib%08d".format(idx), title = "Library $idx", duration = 200, isLocal = false),
                artists = listOf(ArtistEntity(id = "lib_art_${idx / 3}", name = "Library Artist ${idx / 3}")),
            )
        }

    @Test
    fun `short history is completed by the library and refreshing brings other mixes when AI fails`() = runBlocking {
        coEvery { context.readAiConfig() } returns AiServiceConfig(apiKey = "sk-or-test", model = "")
        coEvery { repository.recentSongsForTopMixes(any()) } returns sampleSongs(9)
        coEvery { repository.librarySongsForTopMixes(any()) } returns librarySongs()
        coEvery {
            AiTextService.complete(any(), any(), any(), any(), any(), any(), any(), any())
        } throws re.muwmix.yuma.ai.AiServiceException(AiTextService.TimeoutMessage, status = 408)
        val saved = mutableListOf<List<GeneratedLibraryTopMix>>()
        coEvery { repository.replaceTopMixes(capture(saved)) } returns Unit

        val useCase = RefreshLibraryTopMixesUseCase(context, repository)
        assertEquals(RefreshLibraryTopMixesResult.Success, useCase())
        Thread.sleep(5)
        assertEquals(RefreshLibraryTopMixesResult.Success, useCase())

        assertEquals(listOf(5, 5), saved.map { it.size })
        assertTrue(saved[0].map { it.description } != saved[1].map { it.description })
    }

    @Test
    fun `missing AI mixes are completed without repeating songs`() = runBlocking {
        coEvery { context.readAiConfig() } returns AiServiceConfig(apiKey = "sk-or-test", model = "")
        coEvery { repository.recentSongsForTopMixes(any()) } returns sampleSongs(9)
        coEvery { repository.librarySongsForTopMixes(any()) } returns librarySongs()
        coEvery {
            AiTextService.complete(any(), any(), any(), any(), any(), any(), any(), any())
        } returns """{"mixes":[{"title":"Mix Calmo","description":"Calmo","songIds":[1,"2",3,4,5,6,7,8]}]}"""
        val saved = slot<List<GeneratedLibraryTopMix>>()
        coEvery { repository.replaceTopMixes(capture(saved)) } returns Unit

        RefreshLibraryTopMixesUseCase(context, repository)()

        assertEquals(5, saved.captured.size)
        assertEquals("Mix Calmo", saved.captured.first().title)
        val ids = saved.captured.flatMap { mix -> mix.tracks.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `RefreshLibraryTopMixesUseCase rethrows CancellationException instead of swallowing it`() = runBlocking {
        val songs = sampleSongs(10)
        coEvery { context.readAiConfig() } returns AiServiceConfig(apiKey = "sk-or-test", model = "openrouter/free")
        coEvery { repository.recentSongsForTopMixes(any()) } returns songs
        coEvery { repository.librarySongsForTopMixes(any()) } returns emptyList()
        coEvery {
            AiTextService.complete(any(), any(), any(), any(), any(), any(), any(), any())
        } throws CancellationException("cancelled")

        val useCase = RefreshLibraryTopMixesUseCase(context, repository)
        try {
            useCase()
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun `AiIntegrationSettingsViewModel waits for saveJob before executing testApi`() = runBlocking {
        val saveStarted = CompletableDeferred<Unit>()
        val allowSaveFinish = CompletableDeferred<Unit>()
        var storedKey = ""
        val credentialStore = mockk<OpenRouterCredentialStore>(relaxed = true)
        coEvery { credentialStore.save(any()) } coAnswers {
            saveStarted.complete(Unit)
            allowSaveFinish.await()
            storedKey = firstArg()
        }
        coEvery { context.readAiConfig() } coAnswers {
            AiServiceConfig(apiKey = storedKey, model = "openrouter/free")
        }
        val testCalledWith = CompletableDeferred<String>()
        coEvery { AiTextService.test(any()) } coAnswers {
            val cfg: AiServiceConfig = firstArg()
            testCalledWith.complete(cfg.apiKey)
        }

        val viewModel = AiIntegrationSettingsViewModel(context, credentialStore)
        viewModel.saveApiKey("sk-or-new-key", re.muwmix.yuma.ai.AiProvider.OPENROUTER)
        saveStarted.await()

        viewModel.testApi()
        allowSaveFinish.complete(Unit)

        assertEquals("sk-or-new-key", testCalledWith.await())
    }

    private class InMemoryPreferences : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
