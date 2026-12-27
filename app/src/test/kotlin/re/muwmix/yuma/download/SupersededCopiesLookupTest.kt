package re.muwmix.yuma.download

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import dagger.hilt.android.EntryPointAccessors
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Every copy returned by the lookup is deleted: only the same recording may be there. */
class SupersededCopiesLookupTest {
    private val resolver = mockk<ContentResolver>()
    private val context =
        mockk<Context>(relaxed = true) {
            every { applicationContext } returns this@mockk
            every { contentResolver } returns resolver
        }
    private val none = ExistingDownloadLookup.SupersededCopies()

    @Before
    fun setUp() {
        mockkStatic(EntryPointAccessors::class)
        mockkConstructor(MediaMetadataRetriever::class)
        every { anyConstructed<MediaMetadataRetriever>().setDataSource(any<Context>(), any<Uri>()) } just Runs
        every { anyConstructed<MediaMetadataRetriever>().extractMetadata(any()) } returns null
        every { anyConstructed<MediaMetadataRetriever>().release() } just Runs
    }

    @After
    fun tearDown() = unmockkAll()

    private fun header(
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
        return "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + info
    }

    private fun file(
        codec: String,
        durationSec: Int?,
        content: ByteArray = ByteArray(42),
    ): DownloadedTrack {
        val uri = mockk<Uri>()
        every { resolver.openInputStream(uri) } answers { content.inputStream() }
        return DownloadedTrack("Song", "Artist", durationSec, "Album", 30_000_000L, uri, codec)
    }

    private fun youtube(durationSec: Int) = DownloadedTrack("Song", "Artist", durationSec, "Album", youtubeId = "dQw4w9WgXcQ")

    /** Copies that a new 24-bit FLAC of 200 s makes unnecessary. */
    private fun superseded(vararg downloaded: DownloadedTrack): ExistingDownloadLookup.SupersededCopies {
        val catalog = mockk<DownloadedTrackCatalog>()
        coEvery { catalog.current() } returns DownloadedTracks(downloaded.toList())
        val entryPoint = mockk<DownloadedTrackCatalogEntryPoint>()
        every { entryPoint.downloadedTrackCatalog() } returns catalog
        every { EntryPointAccessors.fromApplication(any(), DownloadedTrackCatalogEntryPoint::class.java) } returns entryPoint
        return runBlocking {
            ExistingDownloadLookup.findSupersededCopies(
                context = context,
                title = "Song",
                artist = "Artist",
                durationSec = 200,
                album = "Album",
                newFlacInfo = LibraryCheck.parseStreamInfo(header(seconds = 200, bits = 24)),
                savedUri = null,
            )
        }
    }

    @Test
    fun `the lower quality copies of the same recording are returned`() {
        val flac = file("flac", durationSec = 201, content = header(seconds = 201, bits = 16))
        val mp3 = file("mp3", durationSec = 199)

        val copies = superseded(flac, mp3, youtube(durationSec = 202))

        assertEquals(listOf(flac.uri), copies.lowerFlacUris)
        assertEquals(listOf(mp3.uri), copies.mp3Uris)
        assertEquals(listOf("dQw4w9WgXcQ"), copies.youtubeIds)
    }

    @Test
    fun `copies that last a few seconds more are another recording`() {
        val flac = file("flac", durationSec = 206, content = header(seconds = 206, bits = 16))

        assertEquals(none, superseded(flac, file("mp3", durationSec = 206), youtube(durationSec = 206)))
    }

    @Test
    fun `a FLAC whose header cannot be read is kept`() {
        assertEquals(none, superseded(file("flac", durationSec = 200)))
    }

    @Test
    fun `an MP3 with no known duration is kept`() {
        assertEquals(none, superseded(file("mp3", durationSec = null)))
    }
}
