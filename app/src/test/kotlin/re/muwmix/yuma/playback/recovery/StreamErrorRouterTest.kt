package re.muwmix.yuma.playback.recovery

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.playback.engine.ytStreamCacheKey
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class StreamErrorRouterTest {
    private lateinit var playerActions: PlaybackRecoveryEngine.PlayerActions
    private lateinit var cacheOps: PlaybackRecoveryEngine.CacheOps
    private lateinit var networkState: PlaybackRecoveryEngine.NetworkState
    private lateinit var loginPrompt: PlaybackRecoveryEngine.LoginPrompt
    private lateinit var networkStallReviver: NetworkStallReviver

    @Before
    fun setUp() {
        playerActions = mockk(relaxed = true)
        cacheOps = mockk(relaxed = true)
        networkState = PlaybackRecoveryEngine.NetworkState { true }
        loginPrompt = mockk(relaxed = true)
        networkStallReviver = mockk(relaxed = true)
    }

    private fun testException(errorCode: Int, cause: Throwable? = null): PlaybackException =
        object : PlaybackException("test", cause, errorCode, mockk(relaxed = true), 0L) {}

    private fun cacheCorruptionError(): PlaybackException {
        val root = IllegalStateException("No valid varint length mask found")
        root.stackTrace = arrayOf(StackTraceElement("androidx.media3.extractor.mkv.VarintReader", "readUnsignedVarint", null, 0))
        return testException(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, IOException("Corrupt container", root))
    }

    @Test
    fun `track change during handleCacheCorruptionRecovery prevents seekTo and skipOnError on new track`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var currentItem = MediaItem.Builder().setMediaId("track-A").build()
        every { playerActions.currentMediaItem } answers { currentItem }
        every { playerActions.currentMediaItemIndex } returns 1
        every { playerActions.mediaItemCount } returns 3
        every { playerActions.currentPosition } returns 12_000L
        every { playerActions.registerRetryAttempt(any()) } returns true
        every { playerActions.shouldAutoSkipOnError() } returns true
        every { cacheOps.handleCacheCorruptionRecovery("track-A") } answers {
            // Usuário pulou para track-B enquanto a limpeza de cache rodava em Dispatchers.IO.
            currentItem = MediaItem.Builder().setMediaId("track-B").build()
        }

        val router = StreamErrorRouter(
            scope = CoroutineScope(dispatcher),
            playerActions = playerActions,
            cacheOps = cacheOps,
            networkState = networkState,
            loginPrompt = loginPrompt,
            networkStallReviver = networkStallReviver,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        val decision = router.onPlayerError(cacheCorruptionError())
        assertEquals(RecoveryDecision.Retry, decision)

        advanceUntilIdle()

        verify(exactly = 1) { cacheOps.handleCacheCorruptionRecovery("track-A") }
        verify(exactly = 0) { playerActions.seekTo(any(), any()) }
        verify(exactly = 0) { playerActions.prepare() }
        verify(exactly = 0) { playerActions.pause() }
    }

    @Test
    fun `out-of-bounds mediaItemIndex during handleCacheCorruptionRecovery does not call seekTo`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        every { playerActions.currentMediaItem } returns MediaItem.Builder().setMediaId("track-A").build()
        every { playerActions.currentMediaItemIndex } returns 2
        var count = 3
        every { playerActions.mediaItemCount } answers { count }
        every { playerActions.registerRetryAttempt(any()) } returns true
        every { cacheOps.handleCacheCorruptionRecovery("track-A") } answers {
            count = 1
        }

        val router = StreamErrorRouter(
            scope = CoroutineScope(dispatcher),
            playerActions = playerActions,
            cacheOps = cacheOps,
            networkState = networkState,
            loginPrompt = loginPrompt,
            networkStallReviver = networkStallReviver,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        router.onPlayerError(cacheCorruptionError())
        advanceUntilIdle()

        verify(exactly = 0) { playerActions.seekTo(any(), any()) }
        verify(exactly = 0) { playerActions.prepare() }
    }

    @Test
    fun `ERROR_CODE_IO_FILE_NOT_FOUND awaits onLocalFileMissing before retrying and guards against infinite loops`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        every { playerActions.currentMediaItem } returns MediaItem.Builder().setMediaId("yt-song-1").build()
        every { playerActions.currentMediaItemIndex } returns 0
        every { playerActions.mediaItemCount } returns 2
        every { playerActions.currentPosition } returns 5_000L
        every { playerActions.registerRetryAttempt("yt-song-1") } returns true
        every { playerActions.shouldAutoSkipOnError() } returns false

        val router = StreamErrorRouter(
            scope = CoroutineScope(dispatcher),
            playerActions = playerActions,
            cacheOps = cacheOps,
            networkState = networkState,
            loginPrompt = loginPrompt,
            networkStallReviver = networkStallReviver,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        val missingError = testException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        val first = router.onPlayerError(missingError)
        assertEquals(RecoveryDecision.Retry, first)
        advanceUntilIdle()

        verifyOrder {
            cacheOps.onLocalFileMissing("yt-song-1")
            cacheOps.handleStreamFailureRecovery("yt-song-1")
            playerActions.seekTo(0, 5_000L)
            playerActions.prepare()
        }

        // Segunda ocorrência na mesma faixa deve ativar a guarda contra loop infinito e encerrar.
        val second = router.onPlayerError(missingError)
        assertEquals(RecoveryDecision.Stop, second)
        verify(exactly = 1) { cacheOps.onLocalFileMissing("yt-song-1") }
        verify(exactly = 1) { playerActions.pause() }
    }

    @Test
    fun `ERROR_CODE_IO_FILE_NOT_FOUND falls back to stopOnError when onLocalFileMissing fails and track unchanged`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        every { playerActions.currentMediaItem } returns MediaItem.Builder().setMediaId("yt-song-2").build()
        every { playerActions.currentMediaItemIndex } returns 0
        every { playerActions.mediaItemCount } returns 2
        every { playerActions.shouldAutoSkipOnError() } returns false
        every { cacheOps.onLocalFileMissing("yt-song-2") } throws IOException("disk error")

        val router = StreamErrorRouter(
            scope = CoroutineScope(dispatcher),
            playerActions = playerActions,
            cacheOps = cacheOps,
            networkState = networkState,
            loginPrompt = loginPrompt,
            networkStallReviver = networkStallReviver,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        val decision = router.onPlayerError(testException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertEquals(RecoveryDecision.Retry, decision)
        advanceUntilIdle()

        verify(exactly = 0) { playerActions.seekTo(any(), any()) }
        verify(exactly = 1) { playerActions.pause() }
    }

    @Test
    fun `connection error purges playerCache resource before calling forceRevivePlayback`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        every { playerActions.currentMediaItem } returns MediaItem.Builder().setMediaId("yt-conn-1").build()
        every { playerActions.registerRetryAttempt("yt-conn-1") } returns true
        every { networkStallReviver.forceRevivePlayback() } returns true

        val router = StreamErrorRouter(
            scope = CoroutineScope(dispatcher),
            playerActions = playerActions,
            cacheOps = cacheOps,
            networkState = networkState,
            loginPrompt = loginPrompt,
            networkStallReviver = networkStallReviver,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        val decision = router.onPlayerError(testException(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(RecoveryDecision.Retry, decision)
        advanceUntilIdle()

        verifyOrder {
            cacheOps.playerCache.removeResource(ytStreamCacheKey("yt-conn-1"))
            networkStallReviver.forceRevivePlayback()
        }
    }
}
