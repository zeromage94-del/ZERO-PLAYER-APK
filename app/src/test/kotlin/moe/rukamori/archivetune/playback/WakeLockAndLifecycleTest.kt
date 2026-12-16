package moe.rukamori.archivetune.playback

import android.os.PowerManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.media3.common.Player
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import moe.rukamori.archivetune.constants.PersistentQueueKey
import moe.rukamori.archivetune.constants.StopMusicOnTaskClearKey
import moe.rukamori.archivetune.constants.WakelockKey
import moe.rukamori.archivetune.playback.service.MusicServiceLifecycle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeLockAndLifecycleTest {
    @Test
    fun `createPlaybackWakeLock sets ZeroPlayer tag and non-reference-counted mode`() {
        val powerManager = mockk<PowerManager>()
        val wakeLock = mockk<PowerManager.WakeLock>(relaxed = true)
        every {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, MusicService.WAKELOCK_TAG)
        } returns wakeLock

        val created = MusicService.createPlaybackWakeLock(powerManager)

        assertTrue(created === wakeLock)
        verify(exactly = 1) {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZeroPlayer:Playback")
        }
        verify(exactly = 1) { wakeLock.setReferenceCounted(false) }
    }

    @Test
    fun `acquire and release WakeLock use defensive timeout and single guarded release`() {
        val wakeLock = mockk<PowerManager.WakeLock>(relaxed = true)
        var held = false
        every { wakeLock.isHeld } answers { held }
        every { wakeLock.acquire(any()) } answers { held = true }
        every { wakeLock.release() } answers { held = false }

        // Multiple idempotent acquisitions with timeout
        MusicService.acquirePlaybackWakeLock(wakeLock)
        MusicService.acquirePlaybackWakeLock(wakeLock)
        assertTrue(held)
        verify(exactly = 2) { wakeLock.acquire(MusicService.WAKELOCK_TIMEOUT_MS) }

        // Single release clears completely; subsequent release is a no-op
        MusicService.releasePlaybackWakeLock(wakeLock)
        MusicService.releasePlaybackWakeLock(wakeLock)
        assertFalse(held)
        verify(exactly = 1) { wakeLock.release() }
    }

    @Test
    fun `onDestroy and onTaskRemoved respect finalSaveTimeoutMs without hanging main thread`() {
        val prefsFlow = MutableStateFlow<Preferences>(
            mutablePreferencesOf(
                PersistentQueueKey to true,
                StopMusicOnTaskClearKey to false,
                WakelockKey to true,
            ),
        )
        val dataStore = mockk<DataStore<Preferences>> {
            every { data } returns prefsFlow
        }
        val player = mockk<Player>(relaxed = true) {
            every { mediaItemCount } returns 5
            every { isPlaying } returns false
            every { playbackState } returns Player.STATE_READY
        }
        val started = CompletableDeferred<Unit>()
        val delegate = mockk<MusicServiceLifecycle.Delegate>(relaxed = true) {
            every { this@mockk.dataStore } returns dataStore
            every { this@mockk.player } returns player
            every { isWakeLockHeld() } returns true
            coEvery { saveQueueToStorage() } coAnswers {
                started.complete(Unit)
                delay(10_000L)
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val lifecycle = MusicServiceLifecycle(
                scope = scope,
                ioScope = ioScope,
                delegate = delegate,
                finalSaveTimeoutMs = 150L,
            )

            val taskStart = System.nanoTime()
            lifecycle.onTaskRemoved(null)
            val taskElapsedMs = (System.nanoTime() - taskStart) / 1_000_000L
            assertTrue("onTaskRemoved should return promptly after timeout, took ${taskElapsedMs}ms", taskElapsedMs < 1_000L)

            val destroyStart = System.nanoTime()
            lifecycle.onDestroy(callSuper = {})
            val destroyElapsedMs = (System.nanoTime() - destroyStart) / 1_000_000L
            assertTrue("onDestroy should return promptly after timeout, took ${destroyElapsedMs}ms", destroyElapsedMs < 1_000L)
            verify(atLeast = 1) { delegate.releaseWakeLock() }
        } finally {
            scope.cancel()
            ioScope.cancel()
        }
    }

    @Test
    fun `updateWakeLock acquires on playback, renews on transition, and releases on pause or stop`() {
        val prefsFlow = MutableStateFlow<Preferences>(mutablePreferencesOf(WakelockKey to true))
        val dataStore = mockk<DataStore<Preferences>> {
            every { data } returns prefsFlow
        }
        var playing = true
        var playbackState = Player.STATE_READY
        var held = false
        val player = mockk<Player>(relaxed = true) {
            every { isPlaying } answers { playing }
            every { playWhenReady } answers { playing }
            every { this@mockk.playbackState } answers { playbackState }
        }
        val delegate = mockk<MusicServiceLifecycle.Delegate>(relaxed = true) {
            every { this@mockk.dataStore } returns dataStore
            every { this@mockk.player } returns player
            every { isWakeLockHeld() } answers { held }
            every { acquireWakeLock() } answers { held = true }
            every { releaseWakeLock() } answers { held = false }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val lifecycle = MusicServiceLifecycle(scope, ioScope, delegate)
            // Simulate observing WakelockKey=true via reflection-free field check by calling onCreate?
            // Instead directly toggle via the real dataStore flow collector:
            val wakelockField = MusicServiceLifecycle::class.java.getDeclaredField("wakelockEnabled").apply { isAccessible = true }
            wakelockField.setBoolean(lifecycle, true)

            lifecycle.updateWakeLock()
            assertTrue(held)
            verify(exactly = 1) { delegate.acquireWakeLock() }

            // Non-renew call while already held doesn't spam acquire
            lifecycle.updateWakeLock(renew = false)
            verify(exactly = 1) { delegate.acquireWakeLock() }

            // Track transition renews the timeout idempotently
            lifecycle.updateWakeLock(renew = true)
            verify(exactly = 2) { delegate.acquireWakeLock() }

            // Pause releases WakeLock
            playing = false
            lifecycle.updateWakeLock()
            assertFalse(held)
            verify(exactly = 1) { delegate.releaseWakeLock() }
        } finally {
            scope.cancel()
            ioScope.cancel()
        }
    }
}
