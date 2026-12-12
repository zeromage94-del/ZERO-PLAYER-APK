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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.ObjectOutputStream
import java.io.Serializable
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

    /** `queue.bin` files saved by the published 1.4.9 and 2.0.0 Release APKs (R8-renamed classes). */
    @Test
    fun legacyQueueBinFromPublishedReleasesIsMigrated() {
        listOf("queue-1.4.9.ser", "queue-2.0.0.ser").forEach { name ->
            jsonFile.delete()
            legacyFile.writeBytes(checkNotNull(javaClass.getResourceAsStream("/legacy-queue/$name")).use { it.readBytes() })

            val restored = checkNotNull(PersistedQueueFile(filesDir).read()) { name }

            val item = restored.items.single()
            assertEquals("ko70cExuzZM", item.id)
            assertEquals("The Fate of Ophelia", item.title)
            assertEquals(listOf(MediaMetadata.Artist("UCPC0L1d253x-KuMNwa05TpA", "Taylor Swift")), item.artists)
            assertEquals(239, item.duration)
            assertTrue(item.thumbnailUrl!!.startsWith("https://i.ytimg.com/vi/ko70cExuzZM/"))
            assertEquals("DA9C11612054F418", item.setVideoId)
            assertTrue(item.isMusicVideo)
            assertFalse(item.explicit)
            assertFalse(item.liked)
            assertEquals(0, restored.mediaItemIndex)
            assertEquals(QueueType.YOUTUBE, restored.queueType)
            assertEquals(
                QueueData.YouTubeData("ko70cExuzZM", "PLDIoUOhQQPlXr63I_vwF9GD8sAKh77dWU"),
                restored.queueData,
            )
            assertFalse(legacyFile.exists())
            assertEquals(restored, PersistedQueueFile(filesDir).read())
        }
    }

    @Test
    fun renamedLegacyQueuePreservesEveryFieldQueueTypeAndDate() {
        val dates =
            listOf(
                LocalDateTime.of(2026, 1, 2, 3, 4, 5, 600_000_000),
                LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                LocalDateTime.of(2026, 1, 2, 3, 4),
                LocalDateTime.of(2026, 1, 2, 0, 0),
            )
        val cases =
            listOf(
                queue(QueueType.LIST, null),
                queue(QueueType.YOUTUBE, QueueData.YouTubeData("v1", "PL1", "params", true)),
                queue(QueueType.YOUTUBE_ALBUM_RADIO, QueueData.YouTubeAlbumRadioData("PL2", 12, "cont", true)),
                queue(QueueType.LOCAL_ALBUM_RADIO, QueueData.LocalAlbumRadioData("album", 3, "PL3", "cont2", true)),
            )
        cases.zip(dates).forEach { (case, date) ->
            val expected = case.copy(items = case.items.map { it.copy(likedDate = date) })
            assertEquals(expected, LegacyQueueReader.read(serializeRenamed(expected).inputStream()))
        }
    }

    /** Same stream an R8 Release build writes: PersistQueue keeps its name, nested classes do not. */
    private fun serializeRenamed(queue: PersistQueue): ByteArray {
        val bytes = ByteArrayOutputStream()
        val output =
            object : ObjectOutputStream(bytes) {
                init {
                    enableReplaceObject(true)
                }

                override fun replaceObject(obj: Any?): Any? =
                    when (obj) {
                        is MediaMetadata ->
                            RenamedMetadata(
                                obj.id, obj.title, obj.artists, obj.duration, obj.thumbnailUrl,
                                obj.album?.let { RenamedAlbum(it.id, it.title) }, obj.setVideoId, obj.spotifyTrackId,
                                obj.isrc, obj.explicit, obj.liked, obj.likedDate, obj.inLibrary, obj.isMusicVideo,
                            )
                        is MediaMetadata.Artist -> RenamedArtist(obj.id, obj.name, obj.thumbnailUrl)
                        is QueueType -> RenamedQueueType()
                        is QueueData.YouTubeData ->
                            RenamedYouTube(obj.videoId, obj.playlistId, obj.endpointParams, obj.followAutomixPreview)
                        is QueueData.YouTubeAlbumRadioData ->
                            RenamedAlbumRadio(obj.playlistId, obj.albumSongCount, obj.continuation, obj.firstTimeLoaded)
                        is QueueData.LocalAlbumRadioData ->
                            RenamedLocalRadio(
                                obj.albumId, obj.startIndex, obj.playlistId, obj.continuation, obj.firstTimeLoaded,
                            )
                        else -> obj
                    }
            }
        output.use { it.writeObject(queue) }
        return bytes.toByteArray()
    }

    @Suppress("unused")
    private class RenamedMetadata(
        val c: String, val d: String, val f: List<MediaMetadata.Artist>, val g: Int, val i: String?, val j: RenamedAlbum?, val o: String?,
        val p: String?, val q: String?, val r: Boolean, val s: Boolean, val t: LocalDateTime?, val u: LocalDateTime?, val v: Boolean,
    ) : Serializable

    @Suppress("unused")
    private class RenamedArtist(val c: String?, val d: String, val f: String?) : Serializable

    @Suppress("unused")
    private class RenamedAlbum(val c: String, val d: String) : Serializable

    private class RenamedQueueType : Serializable

    @Suppress("unused")
    private class RenamedYouTube(val c: String?, val d: String?, val f: String?, val g: Boolean) : Serializable

    @Suppress("unused")
    private class RenamedAlbumRadio(val c: String, val d: Int, val f: String?, val g: Boolean) : Serializable

    @Suppress("unused")
    private class RenamedLocalRadio(
        val c: String, val d: Int, val f: String?, val g: String?, val i: Boolean,
    ) : Serializable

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
