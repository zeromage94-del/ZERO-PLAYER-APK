package re.muwmix.yuma.ui.screens.moodandgenres

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.pages.ExplorePage
import re.muwmix.yuma.utils.reportException
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MoodAndGenresRetryTest {
    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(YouTube)
        mockkStatic(::reportException)
        every { reportException(any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun aFailedRequestIsShownAndCanBeRetried() {
        coEvery { YouTube.explore() } returns Result.failure(IOException("offline"))
        val viewModel = MoodAndGenresViewModel()
        assertTrue(viewModel.hasFailed.value)
        assertNull(viewModel.moodAndGenres.value)

        coEvery { YouTube.explore() } returns Result.success(ExplorePage(newReleaseAlbums = emptyList(), moodAndGenres = emptyList()))
        viewModel.retry()
        assertFalse(viewModel.hasFailed.value)
        assertEquals(emptyList<Any>(), viewModel.moodAndGenres.value)
    }
}
