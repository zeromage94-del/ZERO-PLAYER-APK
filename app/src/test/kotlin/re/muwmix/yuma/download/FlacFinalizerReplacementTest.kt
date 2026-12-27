package re.muwmix.yuma.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import java.io.File
import java.util.UUID

/** A better FLAC takes the place of the same recording only. Another one with the same title stays on the phone. */
class FlacFinalizerReplacementTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = mockk<Context>(relaxed = true)
    private lateinit var album: File
    private lateinit var legacy: File

    @Before
    fun setUp() {
        FlacBatchSummaryTracker.resetForTest()
        album = temp.newFolder("album")
        legacy = temp.newFolder("legacy")
        mockkStatic(Uri::class, SystemClock::class)
        mockkObject(DownloadStorage)
        mockkConstructor(MediaMetadataRetriever::class)
        every { Uri.fromFile(any()) } answers { uriOf(firstArg()) }
        every { SystemClock.elapsedRealtime() } returns 1_000L
        coEvery { DownloadStorage.readFolders(any(), any(), any(), any()) } returns
            listOf(AlbumFolder.FileFolder(context, legacy, writable = false))
        every { anyConstructed<MediaMetadataRetriever>().setDataSource(any<Context>(), any<Uri>()) } just Runs
        every { anyConstructed<MediaMetadataRetriever>().release() } just Runs
    }

    @After
    fun tearDown() {
        FlacBatchSummaryTracker.resetForTest()
        unmockkAll()
    }

    private fun uriOf(file: File): Uri =
        mockk(relaxed = true) {
            every { this@mockk.toString() } returns "file://${file.absolutePath}"
            every { scheme } returns "file"
            every { path } returns file.absolutePath
        }

    private fun mp3Duration(seconds: Int) {
        every { anyConstructed<MediaMetadataRetriever>().extractMetadata(any()) } returns "${seconds * 1000}"
    }

    private fun flac(
        seconds: Int,
        bits: Int,
    ): ByteArray {
        val rate = 44_100
        val samples = rate.toLong() * seconds
        val info = ByteArray(34)
        info[10] = (rate shr 12).toByte()
        info[11] = (rate shr 4).toByte()
        info[12] = (((rate and 0xF) shl 4) or (1 shl 1) or ((bits - 1) shr 4)).toByte()
        info[13] = ((((bits - 1) and 0xF) shl 4) or ((samples shr 32) and 0xF).toInt()).toByte()
        for (i in 0 until 4) info[14 + i] = (samples shr (24 - 8 * i)).toByte()
        return ("fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + info).copyOf(100_000)
    }

    private fun save(
        new: ByteArray,
        superseded: File? = null,
    ) {
        val tmp = temp.newFile("download.part").apply { writeBytes(new) }
        val finalizer = FlacFinalizer(context, canRetryWrite = { false }, isStopped = { false }, wasCancelledByUser = { false })
        val request =
            FlacFinalizeRequest(
                workId = UUID.randomUUID(),
                song = Song(song = SongEntity(id = "local_finalizer_song", title = "Song"), artists = emptyList()),
                title = "Song",
                artist = "Artist",
                album = "Album",
                baseName = "Song",
                tmp = tmp,
                target = AlbumFolder.FileFolder(context, album, writable = true),
                prefetchedCover = null,
                prefetchedLyrics = null,
                trackInfo = null,
                entryPoint = mockk(relaxed = true),
                supersededFlacUri = superseded?.let(::uriOf),
                requestedQuality = FlacQuality.HI_RES,
                trackNumber = null,
                discNumber = null,
                cdQualityFallback = false,
                startedAtMs = 0L,
                queuedOthers = 1,
                allowFallback = false,
            )
        assertTrue(runBlocking { finalizer.finalize(request) } is FlacFinalizeOutcome.Saved)
    }

    private fun bitsIn(folder: File): Map<String, Int?> =
        folder.listFiles().orEmpty().associate { it.name to LibraryCheck.parseStreamInfo(it.readBytes())?.bitsPerSample }

    @Test
    fun `another recording with the same title stays in the album folder`() {
        File(album, "Song.flac").writeBytes(flac(seconds = 20, bits = 16))

        save(flac(seconds = 26, bits = 24))

        assertEquals(mapOf("Song.flac" to 16, "Song (2).flac" to 24), bitsIn(album))
    }

    @Test
    fun `the same recording gives its place to the better file`() {
        File(album, "Song.flac").writeBytes(flac(seconds = 20, bits = 16))

        save(flac(seconds = 21, bits = 24))

        assertEquals(mapOf("Song.flac" to 24), bitsIn(album))
    }

    @Test
    fun `a file whose header cannot be read is not deleted`() {
        File(album, "Song.flac").writeBytes(ByteArray(100_000))

        save(flac(seconds = 20, bits = 24))

        assertEquals(mapOf("Song.flac" to null, "Song (2).flac" to 24), bitsIn(album))
    }

    @Test
    fun `an MP3 of another recording is not deleted`() {
        mp3Duration(seconds = 26)
        File(album, "Song.mp3").writeBytes(ByteArray(100_000))

        save(flac(seconds = 20, bits = 24))

        assertEquals(setOf("Song.mp3", "Song.flac"), bitsIn(album).keys)
    }

    @Test
    fun `the MP3 of the same recording is deleted`() {
        mp3Duration(seconds = 20)
        File(album, "Song.mp3").writeBytes(ByteArray(100_000))

        save(flac(seconds = 20, bits = 24))

        assertEquals(setOf("Song.flac"), bitsIn(album).keys)
    }

    @Test
    fun `the lower quality file of another folder stays when it is another recording`() {
        val old = File(legacy, "Song.flac").apply { writeBytes(flac(seconds = 26, bits = 16)) }

        save(flac(seconds = 20, bits = 24), superseded = old)

        assertTrue(old.exists())
    }

    @Test
    fun `the lower quality file of another folder is deleted when it is the same recording`() {
        val old = File(legacy, "Song.flac").apply { writeBytes(flac(seconds = 20, bits = 16)) }

        save(flac(seconds = 20, bits = 24), superseded = old)

        assertEquals(emptyMap<String, Int?>(), bitsIn(legacy))
        assertEquals(mapOf("Song.flac" to 24), bitsIn(album))
    }
}
