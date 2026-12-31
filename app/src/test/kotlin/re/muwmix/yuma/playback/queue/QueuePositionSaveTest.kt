package re.muwmix.yuma.playback.queue

import android.net.Uri
import android.os.Bundle
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.PersistPlayerState
import re.muwmix.yuma.playback.queues.EmptyQueue
import re.muwmix.yuma.playback.queues.Queue
import java.io.File

class QueuePositionSaveTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val queueJson: File get() = tmp.root.resolve(PersistedQueueFile.QUEUE_JSON_FILE)
    private var snapshot: QueueSaveSnapshot? = null

    private val delegate =
        object : QueuePersistenceStore.Delegate {
            override fun isRestoringPersistentState() = false

            override fun getSaveSnapshot() = snapshot

            override fun applyInitialQueue(
                continuationQueue: Queue,
                title: String?,
                items: List<MediaItem>,
                startIndex: Int,
                positionMs: Long,
            ) = Unit

            override fun applyBackfillItems(
                leadingItems: List<MediaItem>,
                trailingItems: List<MediaItem>,
            ) = Unit

            override fun getMediaItemCount() = 0

            override fun applyPlayerState(
                playerState: PersistPlayerState,
                restoredQueue: Boolean,
            ) = Unit
        }

    private val store by lazy {
        QueuePersistenceStore(
            filesDir = tmp.root,
            dataStore = mockk<DataStore<Preferences>>(relaxed = true),
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            delegate = delegate,
        )
    }

    @Before
    fun setup() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers { mockk<Uri>(relaxed = true) }
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
    }

    @After
    fun tearDown() = unmockkAll()

    private fun item(id: String): MediaItem =
        MediaItem
            .Builder()
            .setMediaId(id)
            .setUri(mockk<Uri>(relaxed = true))
            .setTag(MediaMetadata(id = id, title = "Title $id", artists = emptyList(), duration = 200))
            .build()

    private val items = lazy { listOf(item("a"), item("b")) }

    private fun playing(
        position: Long,
        index: Int = 1,
        mediaItems: List<MediaItem> = items.value,
    ) = QueueSaveSnapshot(
        currentQueue = EmptyQueue,
        queueTitle = "Mix",
        mediaItems = mediaItems,
        currentMediaItemIndex = index,
        currentPosition = position,
        playWhenReady = true,
        repeatMode = Player.REPEAT_MODE_OFF,
        shuffleModeEnabled = false,
        volume = 1f,
        playbackState = Player.STATE_READY,
    )

    private fun save(state: QueueSaveSnapshot) =
        runBlocking {
            snapshot = state
            store.saveFinalQueueDetached(this)?.join()
        }

    @Test
    fun onlyThePositionMovingDoesNotRewriteTheQueue() {
        save(playing(position = 10_000L))
        assertTrue(queueJson.delete())

        save(playing(position = 20_000L))
        assertFalse(queueJson.exists())
        val state = store.readPersistentObject<PersistPlayerState>(QueuePersistenceStore.PERSISTENT_PLAYER_STATE_FILE)
        assertEquals(20_000L, state?.currentPosition)
    }

    @Test
    fun systemResumeReadsTheLatestPosition() {
        save(playing(position = 10_000L))
        save(playing(position = 95_000L))

        assertEquals(10_000L, store.readPersistedQueue()?.position)
        assertEquals(95_000L, QueuePersistenceStore.readQueueWithPosition(tmp.root)?.position)
    }

    @Test
    fun changingTrackOrItsDataRewritesTheQueue() {
        save(playing(position = 10_000L))

        save(playing(position = 0L, index = 0))
        assertEquals(0, store.readPersistedQueue()?.mediaItemIndex)

        save(playing(position = 0L, index = 0, mediaItems = listOf(item("a"), item("c"))))
        assertEquals(listOf("a", "c"), store.readPersistedQueue()?.items?.map { it.id })
    }

    @Test
    fun clearingThePersistedFilesForcesAFullSave() {
        save(playing(position = 10_000L))
        store.clearPersistedQueueFiles()
        assertFalse(queueJson.exists())

        save(playing(position = 10_000L))
        assertEquals(2, store.readPersistedQueue()?.items?.size)
    }
}
