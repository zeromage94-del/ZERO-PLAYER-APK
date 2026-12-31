/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.queue

import re.muwmix.yuma.playback.MusicService

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.HideVideoKey
import re.muwmix.yuma.constants.PersistentQueueKey
import re.muwmix.yuma.extensions.SilentHandler
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.extensions.toContinuationQueue
import re.muwmix.yuma.extensions.toPersistQueue
import re.muwmix.yuma.extensions.toQueue
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.PersistPlayerState
import re.muwmix.yuma.models.PersistQueue
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.playback.queues.filterBlockedArtists
import re.muwmix.yuma.playback.queues.Queue
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.getAsync
import re.muwmix.yuma.utils.reportException
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable
import java.util.concurrent.atomic.AtomicLong

internal data class QueueSaveSnapshot(
    val currentQueue: Queue,
    val queueTitle: String?,
    val mediaItems: List<MediaItem>,
    val currentMediaItemIndex: Int,
    val currentPosition: Long,
    val playWhenReady: Boolean,
    val repeatMode: Int,
    val shuffleModeEnabled: Boolean,
    val volume: Float,
    val playbackState: Int,
) {
    /**
     * Assinatura do arquivo da fila, sem a posição: tocando, só ela muda, e a posição vai no arquivo pequeno do
     * estado. A fila e os dados de cada faixa entram por identidade: trocar qualquer um muda a assinatura.
     */
    fun queueFingerprint(): Long {
        var hash = 1125899906842597L
        fun mix(value: Long) {
            hash = 31 * hash + value
        }
        mix(System.identityHashCode(currentQueue).toLong())
        mix(queueTitle.hashCode().toLong())
        mix(mediaItems.size.toLong())
        mediaItems.forEach {
            mix(it.mediaId.hashCode().toLong())
            mix(System.identityHashCode(it.localConfiguration?.tag).toLong())
        }
        mix(currentMediaItemIndex.toLong())
        return hash
    }

    /** Assinatura de tudo o que vai para o disco: igual à última gravada = nada mudou (player parado). */
    fun persistFingerprint(): Long {
        var hash = queueFingerprint()
        fun mix(value: Long) {
            hash = 31 * hash + value
        }
        mix(currentPosition)
        mix(if (playWhenReady) 1L else 0L)
        mix(repeatMode.toLong())
        mix(if (shuffleModeEnabled) 1L else 0L)
        mix(volume.toRawBits().toLong())
        mix(playbackState.toLong())
        return hash
    }
}

internal class QueuePersistenceStore(
    private val filesDirProvider: () -> File,
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val database: MusicDatabase? = null,
    private val delegate: Delegate,
) {
    constructor(
        filesDir: File,
        dataStore: DataStore<Preferences>,
        scope: CoroutineScope,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        database: MusicDatabase? = null,
        delegate: Delegate,
    ) : this(
        filesDirProvider = { filesDir },
        dataStore = dataStore,
        scope = scope,
        ioDispatcher = ioDispatcher,
        database = database,
        delegate = delegate,
    )

    interface Delegate {
        fun isRestoringPersistentState(): Boolean
        fun getSaveSnapshot(): QueueSaveSnapshot?
        fun applyInitialQueue(
            continuationQueue: Queue,
            title: String?,
            items: List<MediaItem>,
            startIndex: Int,
            positionMs: Long,
        )
        fun applyBackfillItems(leadingItems: List<MediaItem>, trailingItems: List<MediaItem>)
        fun getMediaItemCount(): Int
        fun applyPlayerState(playerState: PersistPlayerState, restoredQueue: Boolean)
    }

    private val persistentStateLock = Any()
    private val filesDir: File by lazy { filesDirProvider() }
    private val queueFile: PersistedQueueFile by lazy { PersistedQueueFile(filesDir) }
    private val persistentSaveGeneration = AtomicLong(0L)
    private val restoredQueueHydrationGeneration = AtomicLong(0L)
    @Volatile
    private var isHydratingRestoredQueue = false
    private var restoredQueueBackfillJob: Job? = null
    private var saveJob: Job? = null
    /** [QueueSaveSnapshot.persistFingerprint] do último estado gravado; null = gravar na próxima vez. */
    @Volatile
    private var lastSavedFingerprint: Long? = null
    /** [QueueSaveSnapshot.queueFingerprint] do arquivo da fila que está no disco; null = gravar na próxima vez. */
    @Volatile
    private var lastSavedQueueFingerprint: Long? = null
    @Volatile
    internal var isRestoringPersistentState = false

    inline fun <reified T> readPersistentObject(fileName: String): T? {
        val payload = readPersistentObjectInternal(fileName) ?: return null
        check(payload is T) { "Unexpected persistent payload type for $fileName" }
        return payload
    }

    fun readPersistentObjectInternal(fileName: String): Any? =
        synchronized(persistentStateLock) { readObject(filesDir.resolve(fileName)) }

    /** Reads `queue_v2.json`, migrating or discarding a legacy `queue.bin` when needed. */
    fun readPersistedQueue(): PersistQueue? = queueFile.read()

    fun writePersistentObject(fileName: String, payload: Serializable) {
        val persistentFile = filesDir.resolve(fileName)
        val tempFile = filesDir.resolve("$fileName.tmp")

        synchronized(persistentStateLock) {
            runCatching {
                FileOutputStream(tempFile).use { fos ->
                    ObjectOutputStream(fos).use { output ->
                        output.writeObject(payload)
                        output.flush()
                    }
                }
                if (!tempFile.renameTo(persistentFile)) {
                    if (persistentFile.exists() && !persistentFile.delete()) error("Could not replace $fileName")
                    if (!tempFile.renameTo(persistentFile)) error("Could not atomically move $fileName")
                }
            }.onFailure {
                runCatching { tempFile.delete() }
                reportException(it)
            }
        }
    }

    fun clearPersistedQueueFiles() {
        saveJob?.cancel()
        saveJob = null
        persistentSaveGeneration.incrementAndGet()
        lastSavedFingerprint = null
        lastSavedQueueFingerprint = null
        queueFile.delete()
        synchronized(persistentStateLock) {
            listOf(PERSISTENT_PLAYER_STATE_FILE, PERSISTENT_AUTOMIX_FILE).forEach { fileName ->
                val persistentFile = filesDir.resolve(fileName)
                val tempFile = filesDir.resolve("$fileName.tmp")
                runCatching {
                    if (persistentFile.exists() && !persistentFile.delete()) {
                        Timber.tag(TAG).w("Failed to delete persistent file: $fileName")
                    }
                    if (tempFile.exists() && !tempFile.delete()) {
                        Timber.tag(TAG).w("Failed to delete temporary persistent file: $fileName")
                    }
                }.onFailure {
                    Timber.tag(TAG).w(it, "Failed to clear persistent file: $fileName")
                }
            }
        }
    }

    fun cancelRestoredQueueHydration() {
        restoredQueueHydrationGeneration.incrementAndGet()
        restoredQueueBackfillJob?.cancel()
        restoredQueueBackfillJob = null
        isHydratingRestoredQueue = false
    }

    suspend fun saveQueueToDisk(immediate: Boolean = false) {
        saveJob?.cancel()
        if (immediate) {
            saveJob = null
            performSaveQueueToDisk()
            return
        }
        val job = scope.launch(SilentHandler) {
            delay(SAVE_DEBOUNCE_MS)
            performSaveQueueToDisk()
        }
        saveJob = job
        job.join()
    }

    private class CapturedQueue(
        val generation: Long,
        /** null = a fila no disco já é esta; só o estado do player é gravado. */
        val queue: PersistQueue?,
        val playerState: PersistPlayerState,
        val fingerprint: Long,
        val queueFingerprint: Long,
    )

    private suspend fun performSaveQueueToDisk() {
        val saveGeneration = persistentSaveGeneration.get()
        val captured = withContext(Dispatchers.Main.immediate) { captureQueue(saveGeneration) } ?: return
        withContext(ioDispatcher) { writeCaptured(captured) }
    }

    /** Lê o estado do player: só na thread principal. null = nada a gravar (ou nada mudou). */
    private fun captureQueue(saveGeneration: Long): CapturedQueue? {
        if (
            saveGeneration != persistentSaveGeneration.get() ||
            isRestoringPersistentState ||
            delegate.isRestoringPersistentState() ||
            isHydratingRestoredQueue
        ) {
            return null
        }

        val queueSnapshot = delegate.getSaveSnapshot() ?: return null
        val fingerprint = queueSnapshot.persistFingerprint()
        if (fingerprint == lastSavedFingerprint) return null
        val queueFingerprint = queueSnapshot.queueFingerprint()
        val persistQueue = if (queueFingerprint == lastSavedQueueFingerprint) {
            null
        } else {
            val mediaItemsSnapshot = queueSnapshot.mediaItems.mapNotNull { toPersistableMetadata(it) }
            if (mediaItemsSnapshot.isEmpty()) return null
            queueSnapshot.currentQueue.toPersistQueue(
                title = queueSnapshot.queueTitle,
                items = mediaItemsSnapshot,
                mediaItemIndex = queueSnapshot.currentMediaItemIndex,
                position = queueSnapshot.currentPosition,
            )
        }
        val persistPlayerState = PersistPlayerState(
            playWhenReady = queueSnapshot.playWhenReady,
            repeatMode = queueSnapshot.repeatMode,
            shuffleModeEnabled = queueSnapshot.shuffleModeEnabled,
            volume = queueSnapshot.volume,
            currentPosition = queueSnapshot.currentPosition,
            currentMediaItemIndex = queueSnapshot.currentMediaItemIndex,
            playbackState = queueSnapshot.playbackState,
        )

        return CapturedQueue(saveGeneration, persistQueue, persistPlayerState, fingerprint, queueFingerprint)
    }

    private fun writeCaptured(captured: CapturedQueue) {
        if (captured.generation != persistentSaveGeneration.get()) return
        val queueWritten = captured.queue?.let { queue ->
            queueFile.write(queue).onFailure { reportException(it) }.isSuccess
        } ?: true
        if (captured.generation != persistentSaveGeneration.get()) return
        writePersistentObject(PERSISTENT_PLAYER_STATE_FILE, captured.playerState)
        if (queueWritten) {
            lastSavedQueueFingerprint = captured.queueFingerprint
            lastSavedFingerprint = captured.fingerprint
        }
    }

    /**
     * Gravação final (onDestroy/onTaskRemoved) sem travar a thread principal: o estado é lido agora,
     * antes de o player ser liberado, e o disco é escrito em [writeScope], fora do escopo do serviço
     * (que é cancelado logo em seguida). Chamar na thread principal.
     */
    fun saveFinalQueueDetached(writeScope: CoroutineScope): Job? {
        saveJob?.cancel()
        saveJob = null
        val captured = captureQueue(persistentSaveGeneration.get()) ?: return null
        return writeScope.launch(ioDispatcher + NonCancellable) {
            runCatching { writeCaptured(captured) }.onFailure { reportException(it) }
        }
    }

    suspend fun restorePersistentQueue(persistedQueue: PersistQueue) {
        cancelRestoredQueueHydration()
        val hydrationGeneration = restoredQueueHydrationGeneration.incrementAndGet()
        isHydratingRestoredQueue = true

        val itemQueue = persistedQueue.toQueue()
        val continuationQueue = persistedQueue.toContinuationQueue()
        val hideExplicit = dataStore.getAsync(HideExplicitKey, false)
        val hideVideo = dataStore.getAsync(HideVideoKey, false)
        val blockedIds = database?.getBlockedArtistIds()?.toSet().orEmpty()
        val blockedNames = database?.getBlockedArtistNames()?.map { it.trim().lowercase() }?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val initialStatus =
            itemQueue
                .getInitialStatus()
                .filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .filterBlockedArtists(blockedIds, blockedNames)
        SpotifyPlaceholders.register(initialStatus.items.mapNotNull { it.metadata })

        withContext(Dispatchers.Main) {
            val items = initialStatus.items
            if (items.isEmpty()) {
                if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                    isHydratingRestoredQueue = false
                }
                return@withContext
            }

            val fullIndex = initialStatus.mediaItemIndex.coerceIn(0, items.lastIndex)
            val windowStart = (fullIndex - 20).coerceAtLeast(0)
            val windowEnd = (fullIndex + 50).coerceAtMost(items.size)

            val initialChunk = items.subList(windowStart, windowEnd)
            val relativeIndex = (fullIndex - windowStart).coerceIn(0, initialChunk.lastIndex)

            delegate.applyInitialQueue(
                continuationQueue = continuationQueue,
                title = initialStatus.title,
                items = initialChunk,
                startIndex = relativeIndex,
                positionMs = initialStatus.position,
            )

            if (items.size > initialChunk.size) {
                restoredQueueBackfillJob = scope.launch(SilentHandler) {
                    try {
                        delay(2000)
                        if (!isActive || delegate.getMediaItemCount() == 0) return@launch
                        val leading = if (windowStart > 0) items.subList(0, windowStart) else emptyList()
                        val trailing = if (windowEnd < items.size) items.subList(windowEnd, items.size) else emptyList()
                        delegate.applyBackfillItems(leading, trailing)
                    } finally {
                        if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                            isHydratingRestoredQueue = false
                            restoredQueueBackfillJob = null
                            if (isActive && dataStore.getAsync(PersistentQueueKey, true) && delegate.getMediaItemCount() > 0) {
                                saveQueueToDisk()
                            }
                        }
                    }
                }
            } else {
                if (hydrationGeneration == restoredQueueHydrationGeneration.get()) {
                    isHydratingRestoredQueue = false
                }
            }
        }
    }

    suspend fun restorePersistentPlayerState(playerState: PersistPlayerState, restoredQueue: Boolean) {
        withContext(Dispatchers.Main) {
            delegate.applyPlayerState(playerState, restoredQueue)
        }
    }

    fun toPersistableMetadata(mediaItem: MediaItem): MediaMetadata? =
        Companion.toPersistableMetadata(mediaItem)

    companion object {
        private const val TAG = "QueuePersistenceStore"
        private const val SAVE_DEBOUNCE_MS = 500L
        const val PERSISTENT_QUEUE_FILE = PersistedQueueFile.QUEUE_JSON_FILE
        const val PERSISTENT_PLAYER_STATE_FILE = "player_state.bin"
        const val PERSISTENT_AUTOMIX_FILE = "automix.bin"

        private fun readObject(file: File): Any? {
            if (!file.isFile) return null
            return runCatching {
                file.inputStream().use { fis ->
                    ObjectInputStream(fis).use { input -> input.readObject() }
                }
            }.onFailure {
                Timber.tag(TAG).w(it, "Failed to read persistent file: ${file.name}")
            }.getOrNull()
        }

        /** A fila com a posição mais recente, que fica no arquivo do estado do player. */
        fun readQueueWithPosition(filesDir: File): PersistQueue? {
            val queue = PersistedQueueFile(filesDir).read() ?: return null
            val state = readObject(filesDir.resolve(PERSISTENT_PLAYER_STATE_FILE)) as? PersistPlayerState
            return if (state?.currentMediaItemIndex == queue.mediaItemIndex) queue.copy(position = state.currentPosition) else queue
        }

        fun toPersistableMetadata(mediaItem: MediaItem): MediaMetadata? {
            val tagged = mediaItem.metadata
            if (tagged != null) return tagged

            val id = mediaItem.mediaId.trim().ifBlank {
                mediaItem.localConfiguration?.uri?.toString()?.trim().orEmpty()
            }.takeIf { it.isNotBlank() } ?: return null

            val title = mediaItem.mediaMetadata.title?.toString()?.trim()?.takeIf { !it.isNullOrBlank() } ?: id
            val artistText = mediaItem.mediaMetadata.artist?.toString()?.trim()?.takeIf { !it.isNullOrBlank() }
                ?: mediaItem.mediaMetadata.subtitle?.toString()?.trim()?.takeIf { !it.isNullOrBlank() }
            val artists = artistText?.split(",")?.mapNotNull { it.trim().takeIf(String::isNotBlank) }
                ?.map { MediaMetadata.Artist(id = null, name = it) }.orEmpty()

            val albumTitle = mediaItem.mediaMetadata.albumTitle?.toString()?.trim()?.takeIf { !it.isNullOrBlank() }
            val album = albumTitle?.let { MediaMetadata.Album(id = it, title = it) }

            return MediaMetadata(
                id = id,
                title = title,
                artists = artists,
                duration = -1,
                thumbnailUrl = mediaItem.mediaMetadata.artworkUri?.toString(),
                album = album,
                explicit = false,
                liked = false,
                likedDate = null,
                inLibrary = null,
            )
        }
    }
}
