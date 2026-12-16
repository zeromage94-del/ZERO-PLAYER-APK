package moe.rukamori.archivetune.library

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
import moe.rukamori.archivetune.ai.AiIntegrationSettingsViewModel
import moe.rukamori.archivetune.ai.AiServiceConfig
import moe.rukamori.archivetune.ai.AiTextService
import moe.rukamori.archivetune.ai.OpenRouterCredentialStore
import moe.rukamori.archivetune.ai.readOpenRouterConfig
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.repository.LibraryTopMixRepository
import moe.rukamori.archivetune.utils.dataStore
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
        mockkStatic("moe.rukamori.archivetune.utils.DataStoreKt")
        mockkStatic("moe.rukamori.archivetune.ai.OpenRouterCredentialStoreKt")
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
        coEvery { context.readOpenRouterConfig() } returns AiServiceConfig(apiKey = "sk-or-test", model = "openrouter/free")
        coEvery { repository.recentSongsForTopMixes(any()) } returns songs
        coEvery {
            AiTextService.complete(
                config = any(),
                systemPrompt = any(),
                userPrompt = any(),
                temperature = any(),
                maxTokens = any(),
                jsonMode = true,
            )
        } returns """
            <think>Organizing the user's recent tracks into a mix.</think>
            ```json
            {"mixes":[{"title":"Chill Vibes","description":"Relaxing favorites from recent plays","songIds":["dQw4w9WgX01","dQw4w9WgX02","dQw4w9WgX03"]}]}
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
        coEvery { context.readOpenRouterConfig() } returns AiServiceConfig(apiKey = "", model = "openrouter/free")
        coEvery { repository.recentSongsForTopMixes(any()) } returns songs

        val savedMixes = slot<List<GeneratedLibraryTopMix>>()
        coEvery { repository.replaceTopMixes(capture(savedMixes)) } returns Unit

        val useCase = RefreshLibraryTopMixesUseCase(context, repository)
        val result = useCase()

        assertEquals(RefreshLibraryTopMixesResult.Success, result)
        assertTrue(savedMixes.captured.isNotEmpty())
    }

    @Test
    fun `RefreshLibraryTopMixesUseCase rethrows CancellationException instead of swallowing it`() = runBlocking {
        val songs = sampleSongs(10)
        coEvery { context.readOpenRouterConfig() } returns AiServiceConfig(apiKey = "sk-or-test", model = "openrouter/free")
        coEvery { repository.recentSongsForTopMixes(any()) } returns songs
        coEvery {
            AiTextService.complete(any(), any(), any(), any(), any(), any())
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
        coEvery { context.readOpenRouterConfig() } coAnswers {
            AiServiceConfig(apiKey = storedKey, model = "openrouter/free")
        }
        val testCalledWith = CompletableDeferred<String>()
        coEvery { AiTextService.test(any()) } coAnswers {
            val cfg: AiServiceConfig = firstArg()
            testCalledWith.complete(cfg.apiKey)
        }

        val viewModel = AiIntegrationSettingsViewModel(context, credentialStore)
        viewModel.saveApiKey("sk-or-new-key")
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
