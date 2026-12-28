package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.muwmix.yuma.constants.FlacQuality

class FlacSizeAverageTest {
    private fun file(
        bytesPerSecond: Long,
        bits: Int?,
        seconds: Int = 200,
        codec: String = "flac",
    ) = QobuzDownloadedItem(
        songId = "id",
        title = "Title",
        artist = "Artist",
        album = "Album",
        thumbnailUrl = null,
        badge = "FLAC",
        sizeBytes = bytesPerSecond * seconds,
        durationSec = seconds,
        codec = codec,
        bitsPerSample = bits,
    )

    @Test
    fun `hi-res estimate is the average of what the person really has`() {
        val files = List(9) { file(100_000L, 16) } + file(300_000L, 24)
        assertEquals(120_000L, averageFlacBytesPerSecond(files, FlacQuality.HI_RES))
        assertEquals(120_000L, averageFlacBytesPerSecond(files, FlacQuality.MAX))
    }

    @Test
    fun `cd estimate ignores 24-bit files`() {
        val files = List(10) { file(100_000L, 16) } + List(10) { file(300_000L, 24) }
        assertEquals(100_000L, averageFlacBytesPerSecond(files, FlacQuality.CD))
    }

    @Test
    fun `long tracks weigh more than short ones`() {
        val files = List(9) { file(100_000L, 16, seconds = 100) } + file(200_000L, 24, seconds = 900)
        assertEquals(150_000L, averageFlacBytesPerSecond(files, FlacQuality.HI_RES))
    }

    @Test
    fun `no average without enough evidence`() {
        assertNull(averageFlacBytesPerSecond(emptyList(), FlacQuality.CD))
        assertNull(averageFlacBytesPerSecond(List(9) { file(100_000L, 16) }, FlacQuality.CD))
        // Tudo em 16 bits: baixado em qualidade de CD, não diz nada sobre Hi-Res.
        assertNull(averageFlacBytesPerSecond(List(20) { file(100_000L, 16) }, FlacQuality.HI_RES))
        // MP3, arquivo sem duração e arquivo vazio não contam.
        assertNull(averageFlacBytesPerSecond(List(20) { file(40_000L, null, codec = "mp3") }, FlacQuality.CD))
        assertNull(averageFlacBytesPerSecond(List(20) { file(100_000L, 16, seconds = 0) }, FlacQuality.CD))
    }
}
