package re.muwmix.yuma.ui

import android.app.Application
import android.util.LruCache
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.spyk
import io.mockk.verify
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.lyrics.LyricsHelper
import re.muwmix.yuma.lyrics.language.LyricsRomanizationPreferences
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.host.PlayerConnectionHolder
import re.muwmix.yuma.data.repository.SettingsRepository
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.models.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import re.muwmix.yuma.ui.state.QueueUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Field

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelHandleActionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var viewModel: PlayerViewModel
    private lateinit var lyricsHelper: LyricsHelper
    private lateinit var database: MusicDatabase
    private lateinit var connectionHolder: PlayerConnectionHolder
    private lateinit var audioPlayer: Player
    private val queueWindowsFlow = MutableStateFlow<List<Timeline.Window>>(emptyList())
    private val currentWindowIndexFlow = MutableStateFlow(-1)
    private val playbackErrorFlow = MutableStateFlow<PlaybackException?>(null)
    private val playbackStateFlow = MutableStateFlow(Player.STATE_IDLE)
    private val isPlayingFlow = MutableStateFlow(false)
    private lateinit var playerConnection: PlayerConnection

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Color::class)
        every { Color.parseColor(any()) } returns 0
        
        mockkConstructor(LruCache::class)
        every { anyConstructed<LruCache<Any, Any>>().get(any()) } returns null
        every { anyConstructed<LruCache<Any, Any>>().put(any(), any()) } returns null

        val application = mockk<Application>(relaxed = true)
        lyricsHelper = mockk(relaxed = true)
        database = mockk(relaxed = true)
        audioPlayer = mockk(relaxed = true)
        
        playerConnection = mockk(relaxed = true)
        every { playerConnection.error } returns playbackErrorFlow
        every { playerConnection.playbackState } returns playbackStateFlow
        every { playerConnection.isPlaying } returns isPlayingFlow
        every { playerConnection.database } returns database
        every { playerConnection.player } returns audioPlayer
        every { playerConnection.queueWindows } returns queueWindowsFlow
        every { playerConnection.currentWindowIndex } returns currentWindowIndexFlow
        every { playerConnection.queueTitle } returns MutableStateFlow<String?>(null)
        every { playerConnection.queueOriginRoute } returns MutableStateFlow<String?>(null)
        
        val metadataFlow = MutableStateFlow<MediaMetadata?>(
            MediaMetadata(
                id = "test_track_url",
                title = "Title",
                artists = listOf(MediaMetadata.Artist(id = null, name = "Artist")),
                duration = 100,
                album = null
            )
        )
        every { playerConnection.mediaMetadata } returns metadataFlow
        
        connectionHolder = PlayerConnectionHolder()
        connectionHolder.connection.value = playerConnection

        val settingsRepository = mockk<SettingsRepository>(relaxed = true)
        every { settingsRepository.isBlurBackgroundEnabled() } returns false
        every { settingsRepository.isAutoDownloadLyricsEnabled() } returns false
        every { settingsRepository.isImmersiveEnabled() } returns false
        every { settingsRepository.isShowCodecInfoEnabled() } returns false
        every { settingsRepository.isAlbumCoverGlowEnabled() } returns false
        every { settingsRepository.lyricsRomanizationPrefsFlow } returns MutableStateFlow(re.muwmix.yuma.lyrics.language.LyricsRomanizationPreferences())

        viewModel = spyk(PlayerViewModel(
            application = application,
            connectionHolder = connectionHolder,
            settingsRepository = settingsRepository,
            lyricsHelper = lyricsHelper
        ), recordPrivateCalls = true)
        every { viewModel.refreshLyrics() } returns Unit
        every { viewModel["prepareLyricsEditText"]() } returns Unit
        every { viewModel["saveLyrics"](any<String>()) } returns Unit
        every { viewModel["translateLyrics"](any<String>(), any<Boolean>()) } returns Unit
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkStatic(Color::class)
        unmockkConstructor(LruCache::class)
    }

    private fun setUiState(state: PlayerUiState) {
        val field: Field = PlayerViewModel::class.java.getDeclaredField("_uiState")
        field.isAccessible = true
        val stateFlow = field.get(viewModel) as MutableStateFlow<PlayerUiState>
        stateFlow.value = state
    }

    @Test
    fun `handleAction routes lyrics actions correctly`() = runTest {
        // Arrange
        val trackUrl = "test_track_url"
        setUiState(PlayerUiState(trackUrl = trackUrl, title = "Title", artist = "Artist"))

        // Act & Assert: SearchLyrics
        viewModel.handleAction(PlayerAction.SearchLyrics)
        verify { viewModel.refreshLyrics() }

        // Act & Assert: ForceRefresh
        viewModel.handleAction(PlayerAction.ForceRefresh)
        verify(exactly = 2) { viewModel.refreshLyrics() }

        // Act & Assert: SetLyricsSyncOffset
        viewModel.handleAction(PlayerAction.SetLyricsSyncOffset(500))
        assertEquals(500, viewModel.uiState.value.lyricsSyncOffset)

        // Act & Assert: PrepareLyricsEdit
        viewModel.handleAction(PlayerAction.PrepareLyricsEdit)
        verify { viewModel["prepareLyricsEditText"]() }

        // Act & Assert: SaveLyrics
        viewModel.handleAction(PlayerAction.SaveLyrics("new lyrics"))
        verify { viewModel["saveLyrics"]("new lyrics") }

        // Act & Assert: ApplyLyrics
        viewModel.handleAction(PlayerAction.ApplyLyrics("song1", "test lyrics"))
        verify { viewModel.applyLyrics("song1", "test lyrics") }

        // Act & Assert: TranslateLyrics
        viewModel.handleAction(PlayerAction.TranslateLyrics("RU", false))
        verify { viewModel["translateLyrics"]("RU", false) }
    }

    @Test
    fun `play at the end of the queue starts again with one tap`() = runTest {
        every { audioPlayer.playbackState } returns Player.STATE_ENDED
        every { audioPlayer.playWhenReady } returns true

        viewModel.handleAction(PlayerAction.PlayPause)

        verify(exactly = 1) { audioPlayer.seekToDefaultPosition() }
        verify(exactly = 1) { audioPlayer.playWhenReady = true }
        verify(exactly = 0) { audioPlayer.pause() }
        verify(exactly = 0) { audioPlayer.playWhenReady = false }
    }

    @Test
    fun `play after a failure tries the same song again with one tap`() = runTest {
        playbackErrorFlow.value = mockk<PlaybackException>(relaxed = true) { every { cause } returns null }
        every { audioPlayer.playbackState } returns Player.STATE_IDLE
        every { audioPlayer.playWhenReady } returns true

        viewModel.handleAction(PlayerAction.PlayPause)

        verify(exactly = 1) { playerConnection.dismissPlaybackError() }
        verify(exactly = 1) { audioPlayer.prepare() }
        verify(exactly = 1) { audioPlayer.play() }
        verify(exactly = 0) { audioPlayer.pause() }
    }

    @Test
    fun `a paused song that is buffering is not shown as loading`() = runTest {
        playbackStateFlow.value = Player.STATE_BUFFERING
        testDispatcher.scheduler.runCurrent()
        assertEquals(false, viewModel.uiState.value.isLoading)

        isPlayingFlow.value = true
        testDispatcher.scheduler.runCurrent()
        assertEquals(true, viewModel.uiState.value.isLoading)

        // Tocando, o relógio do progresso roda sem fim: precisa parar antes de o teste acabar.
        isPlayingFlow.value = false
        testDispatcher.scheduler.runCurrent()
    }

    @Test
    fun `handleAction routes queue actions correctly`() = runTest {
        // Queue actions carry window uids, so the player needs a timeline whose window uids are 0..4.
        val timeline = mockk<Timeline>()
        every { timeline.isEmpty } returns false
        every { timeline.windowCount } returns 5
        every { timeline.getWindow(any(), any()) } answers {
            secondArg<Timeline.Window>().also { it.uid = firstArg<Int>() }
        }
        every { audioPlayer.currentTimeline } returns timeline

        viewModel.handleAction(PlayerAction.PlayQueueItem(3))
        verify { audioPlayer.seekToDefaultPosition(3) }

        viewModel.handleAction(PlayerAction.RemoveQueueItem(2))
        verify { audioPlayer.removeMediaItem(2) }

        viewModel.handleAction(PlayerAction.MoveQueueItem(1, 4))
        verify { audioPlayer.moveMediaItem(1, 4) }

        viewModel.handleAction(PlayerAction.ClearQueue)
        verify { connectionHolder.connection.value?.clearQueue() }

        viewModel.handleAction(PlayerAction.ShuffleQueue)
        verify { audioPlayer.shuffleModeEnabled = any() }

        val initialAutoMix = viewModel.uiState.value.isAutoMixEnabled
        viewModel.handleAction(PlayerAction.ToggleAutoMix)
        assertEquals(!initialAutoMix, viewModel.uiState.value.isAutoMixEnabled)
    }

    @Test
    fun `queueState reflects playerConnection queueWindows and currentWindowIndex`() = runTest {
        val window1 = Timeline.Window()
        val window2 = Timeline.Window()
        val windows = listOf(window1, window2)

        queueWindowsFlow.value = windows
        currentWindowIndexFlow.value = 1
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, viewModel.queueState.value.queueWindows.size)
        assertEquals(1, viewModel.queueState.value.currentWindowIndex)
    }
}
