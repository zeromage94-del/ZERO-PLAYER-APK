package re.muwmix.yuma.auth

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    private val completeLogin = mockk<CompleteYouTubeLoginUseCase>()
    private val saveContext = mockk<UpdateYouTubeLoginContextUseCase>(relaxed = true)
    private val viewModel = LoginViewModel(completeLogin, saveContext, mockk(relaxed = true))

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        coEvery { completeLogin(any(), any(), any()) } returns Result.failure(MissingYouTubeDataSyncIdException())
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `cookies of a visitor do not start a login`() {
        viewModel.onCookiesCaptured("VISITOR_INFO1_LIVE=abc; YSC=def")

        coVerify(exactly = 0) { completeLogin(any(), any(), any()) }
        assertEquals(LoginScreenState.Empty, viewModel.screenState.value)
    }

    @Test
    fun `the id of a visitor is not saved over the account in use`() {
        viewModel.onDataSyncIdExtracted("123456789||")

        coVerify(exactly = 0) { saveContext(any()) }

        viewModel.onCookiesCaptured("SAPISID=def")

        coVerify { completeLogin("SAPISID=def", any(), "123456789") }
    }

    @Test
    fun `the login cookie starts it`() {
        viewModel.onCookiesCaptured("VISITOR_INFO1_LIVE=abc; SAPISID=def")

        coVerify(exactly = 1) { completeLogin("VISITOR_INFO1_LIVE=abc; SAPISID=def", any(), any()) }
    }
}
