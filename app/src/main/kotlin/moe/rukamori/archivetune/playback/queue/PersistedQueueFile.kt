package moe.rukamori.archivetune.playback.queue

import moe.rukamori.archivetune.models.PersistQueue
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream

/**
 * Reads and writes the persisted playback queue as versioned JSON ([QUEUE_JSON_FILE]).
 *
 * - Writes are atomic: `queue_v2.json.tmp` is fully written and synced, then renamed.
 * - Reads fall back to the legacy Java-serialized [LEGACY_QUEUE_FILE] once: a readable
 *   legacy queue is migrated to JSON, including those whose classes R8 renamed
 *   ([LegacyQueueReader]); an unreadable one is discarded.
 * - All access goes through one process-wide lock, shared by MusicService and the
 *   media library resolver.
 */
internal class PersistedQueueFile(
    private val filesDir: File,
) {
    fun read(): PersistQueue? =
        synchronized(LOCK) {
            val jsonFile = filesDir.resolve(QUEUE_JSON_FILE)
            if (jsonFile.isFile) {
                val decoded =
                    runCatching { PersistedQueueCodec.decode(jsonFile.readText(Charsets.UTF_8)) }
                        .onFailure { Timber.tag(TAG).w(it, "Discarding unreadable $QUEUE_JSON_FILE") }
                        .getOrNull()
                if (decoded != null) {
                    deleteQuietly(filesDir.resolve(LEGACY_QUEUE_FILE))
                    return@synchronized decoded
                }
                deleteQuietly(jsonFile)
            }
            readLegacyLocked()
        }

    fun write(queue: PersistQueue): Result<Unit> =
        synchronized(LOCK) {
            writeLocked(queue)
        }

    fun delete() {
        synchronized(LOCK) {
            listOf(QUEUE_JSON_FILE, "$QUEUE_JSON_FILE.tmp", LEGACY_QUEUE_FILE, "$LEGACY_QUEUE_FILE.tmp")
                .forEach { deleteQuietly(filesDir.resolve(it)) }
        }
    }

    private fun readLegacyLocked(): PersistQueue? {
        val legacyFile = filesDir.resolve(LEGACY_QUEUE_FILE)
        if (!legacyFile.isFile) return null

        val legacyQueue =
            runCatching {
                legacyFile.inputStream().use { input ->
                    ObjectInputStream(input).use { it.readObject() as? PersistQueue }
                }
            }.recoverCatching {
                legacyFile.inputStream().use(LegacyQueueReader::read)
            }.onFailure { Timber.tag(TAG).w(it, "Discarding unreadable legacy $LEGACY_QUEUE_FILE") }
                .getOrNull()

        // Round-trip through JSON so the result carries canonical QueueType objects.
        val migrated =
            legacyQueue?.let { queue ->
                runCatching { PersistedQueueCodec.decode(PersistedQueueCodec.encode(queue)) }
                    .onFailure { Timber.tag(TAG).w(it, "Legacy queue normalization failed") }
                    .getOrNull()
            }
        if (migrated != null) {
            writeLocked(migrated).onFailure { Timber.tag(TAG).w(it, "Legacy queue migration failed") }
        }
        deleteQuietly(legacyFile)
        return migrated
    }

    private fun writeLocked(queue: PersistQueue): Result<Unit> {
        val target = filesDir.resolve(QUEUE_JSON_FILE)
        val temp = filesDir.resolve("$QUEUE_JSON_FILE.tmp")
        return runCatching {
            val payload = PersistedQueueCodec.encode(queue).toByteArray(Charsets.UTF_8)
            FileOutputStream(temp).use { output ->
                output.write(payload)
                output.flush()
                output.fd.sync()
            }
            if (!temp.renameTo(target)) {
                if (target.exists() && !target.delete()) error("Could not replace $QUEUE_JSON_FILE")
                if (!temp.renameTo(target)) error("Could not atomically move $QUEUE_JSON_FILE")
            }
            deleteQuietly(filesDir.resolve(LEGACY_QUEUE_FILE))
        }.onFailure { deleteQuietly(temp) }
    }

    private fun deleteQuietly(file: File) {
        runCatching { if (file.exists()) file.delete() }
    }

    companion object {
        private const val TAG = "PersistedQueueFile"
        const val QUEUE_JSON_FILE = "queue_v2.json"
        const val LEGACY_QUEUE_FILE = "queue.bin"

        private val LOCK = Any()
    }
}
