package moe.rukamori.archivetune.playback.queue

import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.PersistQueue
import moe.rukamori.archivetune.models.QueueData
import moe.rukamori.archivetune.models.QueueType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.ObjectOutputStream
import java.time.LocalDateTime

class PersistedQueueFileTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val filesDir: File get() = tmp.root
    private val jsonFile: File get() = filesDir.resolve(PersistedQueueFile.QUEUE_JSON_FILE)
    private val legacyFile: File get() = filesDir.resolve(PersistedQueueFile.LEGACY_QUEUE_FILE)

    private fun metadata(id: String) =
        MediaMetadata(
            id = id,
            title = "Title $id",
            artists = listOf(MediaMetadata.Artist(id = "UC$id", name = "Artist $id", thumbnailUrl = "https://t/$id")),
            duration = 245,
            thumbnailUrl = "https://img/$id",
            album = MediaMetadata.Album(id = "MPRE$id", title = "Album $id"),
            setVideoId = "set-$id",
            spotifyTrackId = "sp-$id",
            isrc = "ISRC$id",
            explicit = true,
            liked = true,
            likedDate = LocalDateTime.of(2026, 1, 2, 3, 4, 5, 600_000_000),
            inLibrary = LocalDateTime.of(2025, 12, 31, 23, 59),
            isMusicVideo = true,
        )

    private fun queue(
        type: QueueType,
        data: QueueData?,
    ) = PersistQueue(
        title = "My queue",
        items = listOf(metadata("a"), metadata("b").copy(album = null, likedDate = null, artists = emptyList())),
        mediaItemIndex = 1,
        position = 123_456L,
        queueType = type,
        queueData = data,
    )

    @Test
    fun jsonRoundTripPreservesEveryQueueTypeAndData() {
        val cases =
            listOf(
                queue(QueueType.LIST, null),
                queue(QueueType.YOUTUBE, QueueData.YouTubeData("v1", "PL1", "params", followAutomixPreview = true)),
                queue(QueueType.YOUTUBE_ALBUM_RADIO, QueueData.YouTubeAlbumRadioData("PL2", 12, "cont", true)),
                queue(QueueType.LOCAL_ALBUM_RADIO, QueueData.LocalAlbumRadioData("album", 3, "PL3", "cont2", true)),
            )
        val store = PersistedQueueFile(filesDir)
        cases.forEach { expected ->
            assertTrue(store.write(expected).isSuccess)
            assertEquals(expected, store.read())
        }
    }

    @Test
    fun writeIsAtomicAndLeavesNoTempFile() {
        val store = PersistedQueueFile(filesDir)
        store.write(queue(QueueType.LIST, null)).getOrThrow()

        assertTrue(jsonFile.isFile)
        assertFalse(filesDir.resolve("${PersistedQueueFile.QUEUE_JSON_FILE}.tmp").exists())
        assertTrue(jsonFile.readText().contains("\"version\":${PersistedQueueCodec.VERSION}"))
    }

    @Test
    fun corruptedLegacyQueueBinIsDiscardedSafely() {
        legacyFile.writeBytes(byteArrayOf(0xAC.toByte(), 0xED.toByte(), 0x00, 0x05, 0x73, 0x72, 0x00, 0x03) + "zv6".toByteArray())

        assertNull(PersistedQueueFile(filesDir).read())
        assertFalse(legacyFile.exists())
        assertFalse(jsonFile.exists())
    }

    @Test
    fun readableLegacyQueueBinIsMigratedToJson() {
        val legacy = queue(QueueType.YOUTUBE, QueueData.YouTubeData(videoId = "v9"))
        legacyFile.outputStream().use { ObjectOutputStream(it).use { out -> out.writeObject(legacy) } }

        val restored = PersistedQueueFile(filesDir).read()

        assertEquals(legacy, restored)
        assertFalse(legacyFile.exists())
        assertTrue(jsonFile.isFile)
        assertEquals(legacy, PersistedQueueFile(filesDir).read())
    }

    @Test
    fun corruptedJsonFallsBackToLegacyAndNeverThrows() {
        jsonFile.writeText("{\"version\":2,\"items\":[{\"id\":")
        assertNull(PersistedQueueFile(filesDir).read())
        assertFalse(jsonFile.exists())

        val legacy = queue(QueueType.LIST, null)
        jsonFile.writeText("not json at all")
        legacyFile.outputStream().use { ObjectOutputStream(it).use { out -> out.writeObject(legacy) } }
        assertEquals(legacy, PersistedQueueFile(filesDir).read())
    }

    @Test
    fun unsupportedFutureVersionIsIgnored() {
        jsonFile.writeText("{\"version\":99,\"items\":[],\"mediaItemIndex\":0,\"position\":0}")
        assertNull(PersistedQueueFile(filesDir).read())
    }

    @Test
    fun deleteRemovesJsonAndLegacyFiles() {
        val store = PersistedQueueFile(filesDir)
        store.write(queue(QueueType.LIST, null)).getOrThrow()
        legacyFile.writeText("old")

        store.delete()

        assertFalse(jsonFile.exists())
        assertFalse(legacyFile.exists())
        assertNull(store.read())
    }
}
