package re.muwmix.yuma.download

import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DownloadDeduplicationTest {
    private fun uri(value: String): Uri = mockk { every { this@mockk.toString() } returns value }

    private fun item(
        id: String,
        uri: String?,
        title: String = "Numb",
        artist: String = "Linkin Park",
        badge: String = "FLAC 24-bit",
        rank: Int = LibraryCheck.qualityRank("flac", 24),
        duration: Int = 185,
    ) = QobuzDownloadedItem(
        songId = id,
        title = title,
        artist = artist,
        album = "Meteora",
        thumbnailUrl = null,
        badge = badge,
        sizeBytes = 1L,
        fileUri = uri?.let(::uri),
        durationSec = duration,
        qualityRank = rank,
    )

    @Test
    fun externalAndExternalPrimaryAreTheSameFile() {
        assertEquals(
            LibraryCheck.canonicalMediaKey("content://media/external/audio/media/42"),
            LibraryCheck.canonicalMediaKey("content://media/external_primary/audio/media/42"),
        )
        assertEquals("media:42", LibraryCheck.canonicalMediaKey("content://media/external_primary/audio/media/42"))
        // Outros esquemas ficam como estão.
        assertEquals("file:///sdcard/a.flac", LibraryCheck.canonicalMediaKey("file:///sdcard/a.flac"))
    }

    @Test
    fun sameFileThroughTwoVolumesIsListedOnce() {
        val out =
            dedupeDownloadedItems(
                listOf(
                    item("content://media/external/audio/media/7", "content://media/external/audio/media/7"),
                    item("yt-id", "content://media/external_primary/audio/media/7"),
                ),
            )
        assertEquals(1, out.size)
    }

    @Test
    fun sameTrackInTwoFoldersKeepsTheBestQuality() {
        val out =
            dedupeDownloadedItems(
                listOf(
                    item("a", "content://media/external/audio/media/1", badge = "MP3 320", rank = LibraryCheck.qualityRank("mp3", null)),
                    item("b", "content://media/external/audio/media/2", artist = "Linkin Park, Jay-Z", badge = "FLAC 16-bit", rank = LibraryCheck.qualityRank("flac", 16)),
                    item("c", "content://media/external/audio/media/3"),
                ),
            )
        assertEquals(listOf("c"), out.map { it.songId })
    }

    @Test
    fun differentLengthsAreDifferentRecordings() {
        val out =
            dedupeDownloadedItems(
                listOf(
                    item("a", "content://media/external/audio/media/1", duration = 185),
                    item("b", "content://media/external/audio/media/2", duration = 320),
                ),
            )
        assertEquals(2, out.size)
    }

    @Test
    fun qualityRankOrdersFlac24AboveFlac16AboveMp3() {
        val r24 = LibraryCheck.qualityRank("flac", 24)
        val r16 = LibraryCheck.qualityRank("flac", 16)
        val mp3 = LibraryCheck.qualityRank("mp3", null)
        assert(r24 > r16 && r16 > mp3)
    }

    @Test
    fun sameTrackDownloadsRunOneAtATime() =
        runTest {
            val registry = InFlightDownloads()
            val running = AtomicInteger(0)
            val maxRunning = AtomicInteger(0)
            val key = LibraryCheck.trackIdentity("Numb", "Linkin Park")
            val jobs =
                (1..3).map {
                    async {
                        registry.withTrack(key) {
                            maxRunning.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                            delay(10)
                            running.decrementAndGet()
                        }
                    }
                }
            jobs.forEach { it.await() }
            assertEquals(1, maxRunning.get())
        }

    @Test
    fun finishedFlacServesFlacAndMp3RequestsButMp3OnlyServesMp3() {
        var now = 0L
        val registry = InFlightDownloads(clock = { now })
        val flacKey = LibraryCheck.trackIdentity("Numb", "Linkin Park")
        val mp3Key = LibraryCheck.trackIdentity("Faint", "Linkin Park")
        registry.markFinished(flacKey, 30_000_000L, "flac", 185)
        registry.markFinished(mp3Key, 7_000_000L, "mp3", 162)

        assertNotNull(registry.reusable(flacKey, 186, wantsMp3 = false))
        assertNotNull(registry.reusable(flacKey, 185, wantsMp3 = true))
        assertNotNull(registry.reusable(mp3Key, 162, wantsMp3 = true))
        assertNull(registry.reusable(mp3Key, 162, wantsMp3 = false))
        // Outra gravação (duração bem diferente) não é aproveitada.
        assertNull(registry.reusable(flacKey, 300, wantsMp3 = false))

        now += InFlightDownloads.REUSE_WINDOW_MS + 1
        assertNull(registry.reusable(flacKey, 185, wantsMp3 = false))
    }

    @Test
    fun clearingForgetsFinishedDownloads() {
        val registry = InFlightDownloads(clock = { 0L })
        val key = LibraryCheck.trackIdentity("Numb", "Linkin Park")
        registry.markFinished(key, 1L, "flac", 185)
        registry.clear()
        assertNull(registry.reusable(key, 185, wantsMp3 = false))
    }
}
