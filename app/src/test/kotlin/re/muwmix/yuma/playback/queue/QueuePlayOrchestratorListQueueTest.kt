package re.muwmix.yuma.playback.queue

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.source.ShuffleOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.queues.EmptyQueue
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.Queue

/**
 * A ListQueue used to put only the clicked item in the player and add the rest from a background job
 * whose errors were swallowed: the queue stayed at one song. Now the whole list goes in one call.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QueuePlayOrchestratorListQueueTest {
    @Before
    fun setup() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers { mockk<Uri>(relaxed = true) }
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtimeNanos() } returns 0L
        every { SystemClock.elapsedRealtime() } returns 0L
        every { SystemClock.uptimeMillis() } returns 0L
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun item(id: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setUri(mockk<Uri>(relaxed = true))
            .setTag(MediaMetadata(id = id, title = "Title $id", artists = emptyList(), duration = 200))
            .build()

    private class FakeDelegate : QueuePlayOrchestrator.Delegate {
        var items: List<MediaItem> = emptyList()
        var index = 0
        var setMediaItemCalls = 0
        var setMediaItemsCalls = 0
        val initializing = mutableListOf<Boolean>()

        override fun getCurrentTimeline(): Timeline = Timeline.EMPTY
        override fun getMediaItemCount(): Int = items.size
        override fun getCurrentMediaItemIndex(): Int = index
        override fun cancelIdleStop() = Unit
        override fun promoteToStartedService() = Unit
        override fun ensureStartedAsForeground() = Unit
        override fun cancelRestoredQueueHydration() = Unit
        override fun ensureScopesActive() = Unit
        override fun cancelCrossfade(resetVolume: Boolean, resetPauseAtEnd: Boolean) = Unit
        override fun cancelInfiniteQueueBootstrap() = Unit
        override fun setSuppressAutoPlayback(suppress: Boolean) = Unit
        override fun setInitializingQueue(isInitializing: Boolean) {
            initializing += isInitializing
        }
        override fun isShuffleModeEnabled(): Boolean = false
        override fun setShuffleModeEnabled(enabled: Boolean) = Unit
        override fun setShuffleOrder(shuffleOrder: ShuffleOrder) = Unit
        override fun clearAutomix() = Unit
        override fun setMediaItem(item: MediaItem) {
            setMediaItemCalls++
            items = listOf(item)
            index = 0
        }
        override fun setMediaItems(items: List<MediaItem>, index: Int, positionMs: Long) {
            setMediaItemsCalls++
            this.items = items
            this.index = index
        }
        override fun addMediaItems(items: List<MediaItem>) {
            this.items = this.items + items
        }
        override fun addMediaItems(index: Int, items: List<MediaItem>) {
            this.items = this.items.take(index) + items + this.items.drop(index)
        }
        override fun prepare() = Unit
        override fun stop() = Unit
        override fun clearMediaItems() {
            items = emptyList()
        }
        override fun setPlayWhenReady(playWhenReady: Boolean) = Unit
        override fun onInfiniteQueueEnabled() = Unit
        override fun getPlaybackState(): Int = Player.STATE_READY
        override fun seekToNext() = Unit
        override fun isPlayWhenReady(): Boolean = true
        override fun isSuppressAutoPlayback(): Boolean = false
        override fun getRepeatMode(): Int = Player.REPEAT_MODE_OFF
        override fun triggerPagination(isPlaybackEnded: Boolean) = Unit
    }

    private class Holder : PlaybackQueueManager.QueueHolder {
        override var currentQueue: Queue = EmptyQueue
        override var queueTitle: String? = null
        override var queueOriginRoute: String? = null
    }

    private val emptyDataStore =
        object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flowOf(emptyPreferences())

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = emptyPreferences()
        }

    private fun TestScope.orchestrator(delegate: FakeDelegate) =
        QueuePlayOrchestrator(
            queueHolder = Holder(),
            scope = this,
            dataStore = emptyDataStore,
            delegate = delegate,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

    @Test
    fun `ListQueue puts the whole list in the player at the clicked index`() =
        runTest(UnconfinedTestDispatcher()) {
            val delegate = FakeDelegate()
            val items = (1..5).map { item("s$it") }

            orchestrator(delegate).playQueue(ListQueue(title = "Top 50", items = items, startIndex = 2))
            advanceUntilIdle()

            assertEquals(0, delegate.setMediaItemCalls)
            assertEquals(1, delegate.setMediaItemsCalls)
            assertEquals(items.map { it.mediaId }, delegate.items.map { it.mediaId })
            assertEquals(2, delegate.index)
            assertFalse("initializing flag must be cleared", delegate.initializing.last())
        }

    @Test
    fun `a second click plays the new list instead of keeping one song`() =
        runTest(UnconfinedTestDispatcher()) {
            val delegate = FakeDelegate()
            val orchestrator = orchestrator(delegate)
            val items = (1..4).map { item("s$it") }

            orchestrator.playQueue(ListQueue(items = items, startIndex = 0))
            orchestrator.playQueue(ListQueue(items = items, startIndex = 3))
            advanceUntilIdle()

            assertEquals(4, delegate.items.size)
            assertEquals(3, delegate.index)
            assertTrue(delegate.initializing.isNotEmpty())
            assertFalse(delegate.initializing.last())
        }

    @Test
    fun `out of range start index is coerced into the list`() =
        runTest(UnconfinedTestDispatcher()) {
            val delegate = FakeDelegate()
            val items = (1..3).map { item("s$it") }

            orchestrator(delegate).playQueue(ListQueue(items = items, startIndex = -1))
            advanceUntilIdle()

            assertEquals(3, delegate.items.size)
            assertEquals(0, delegate.index)
        }

    @Test
    fun `blocked artist filter keeps the clicked song at the right index`() {
        val blocked =
            MediaItem.Builder()
                .setMediaId("b")
                .setUri(mockk<Uri>(relaxed = true))
                .setTag(
                    MediaMetadata(
                        id = "b",
                        title = "Blocked",
                        artists = listOf(MediaMetadata.Artist(id = "UC_BLOCKED", name = "Blocked")),
                        duration = 200,
                    ),
                ).build()
        val queue = ListQueue(items = listOf(item("a"), blocked, item("c"), item("d")), startIndex = 2)

        val status = buildListQueueStatus(queue, hideExplicit = false, hideVideo = false, setOf("UC_BLOCKED"), emptySet())

        assertEquals(listOf("a", "c", "d"), status.items.map { it.mediaId })
        assertEquals("c", status.items[status.mediaItemIndex].mediaId)
    }
}
