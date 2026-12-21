package re.muwmix.yuma.library

import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class SmartPlaylistEngineTest {
    private fun makeSong(
        id: String,
        title: String,
        playMs: Long = 0L,
        liked: Boolean = false,
        downloaded: LocalDateTime? = null,
        inLibrary: LocalDateTime? = null,
    ): Song = Song(
        song = SongEntity(
            id = id,
            title = title,
            totalPlayTime = playMs,
            liked = liked,
            dateDownload = downloaded,
            inLibrary = inLibrary,
        ),
        artists = emptyList(),
        album = null,
    )

    @Test
    fun `evaluates HI_RES, FLAC_OFFLINE, RECENT_30D, TOP_50 and FORGOTTEN accurately`() {
        val now = LocalDateTime.of(2026, 12, 7, 12, 0)
        val s1 = makeSong("s1", "HiRes Track", playMs = 500_000, liked = true, downloaded = now.minusDays(2))
        val s2 = makeSong("s2", "CD Flac Track", playMs = 100_000, liked = true, downloaded = now.minusDays(45))
        val s3 = makeSong("s3", "MP3 Track", playMs = 900_000, inLibrary = now.minusDays(5))
        val formats = mapOf(
            "s1" to FormatEntity(id = "s1", itag = 0, mimeType = "audio/flac", codecs = "flac", bitrate = 2_800_000, sampleRate = 96_000, contentLength = 40_000_000L, loudnessDb = null, playbackUrl = null, bitsPerSample = 24),
            "s2" to FormatEntity(id = "s2", itag = 0, mimeType = "audio/flac", codecs = "flac", bitrate = 900_000, sampleRate = 44_100, contentLength = 25_000_000L, loudnessDb = null, playbackUrl = null, bitsPerSample = 16),
            "s3" to FormatEntity(id = "s3", itag = 0, mimeType = "audio/mpeg", codecs = "mp3", bitrate = 320_000, sampleRate = 44_100, contentLength = 8_000_000L, loudnessDb = null, playbackUrl = null),
        )
        val all = listOf(s1, s2, s3)

        assertEquals(listOf("s1"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.HI_RES, all, formats, now).map { it.id })
        assertEquals(listOf("s1", "s2"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.FLAC_OFFLINE, all, formats, now).map { it.id })
        assertEquals(listOf("s1", "s3"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.RECENT_30D, all, formats, now).map { it.id })
        assertEquals(listOf("s3", "s1", "s2"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.TOP_50, all, formats, now).map { it.id })
        assertEquals("s2", SmartPlaylistEngine.evaluate(SmartPlaylistPreset.FORGOTTEN, all, formats, now).first().id)
    }

    @Test
    fun `recognizes local FLAC tracks with dateModified and deduplicates synced plus local copies`() {
        val now = LocalDateTime.of(2026, 12, 17, 12, 0)
        val synced = Song(
            song = SongEntity(id = "yt_1", title = "Vanished", dateDownload = now.minusDays(1)),
            artists = emptyList(),
            album = null,
        )
        val localDup = Song(
            song = SongEntity(id = "content://media/external/audio/media/1", title = "Vanished", isLocal = true, dateModified = now.minusDays(2)),
            artists = emptyList(),
            album = null,
        )
        val localOnly = Song(
            song = SongEntity(id = "content://media/external/audio/media/2", title = "Local HiRes", isLocal = true, dateModified = now.minusDays(3)),
            artists = emptyList(),
            album = null,
        )
        val formats = mapOf(
            "yt_1" to FormatEntity(id = "yt_1", itag = -1, mimeType = "audio/flac", codecs = "flac", bitrate = 1_000_000, sampleRate = 44_100, contentLength = 25_000_000L, loudnessDb = null, playbackUrl = null, bitsPerSample = 16),
            "content://media/external/audio/media/1" to FormatEntity(id = "content://media/external/audio/media/1", itag = -1, mimeType = "audio/flac", codecs = "flac", bitrate = 1_000_000, sampleRate = 44_100, contentLength = 25_000_000L, loudnessDb = null, playbackUrl = null, bitsPerSample = 16),
            "content://media/external/audio/media/2" to FormatEntity(id = "content://media/external/audio/media/2", itag = -1, mimeType = "audio/mp4", codecs = "flac", bitrate = 2_600_000, sampleRate = 96_000, contentLength = 70_000_000L, loudnessDb = null, playbackUrl = null, bitsPerSample = 24),
        )
        val all = listOf(synced, localDup, localOnly)

        assertEquals(listOf("content://media/external/audio/media/2"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.HI_RES, all, formats, now).map { it.id })
        assertEquals(listOf("yt_1", "content://media/external/audio/media/2"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.FLAC_OFFLINE, all, formats, now).map { it.id })
        assertEquals(listOf("yt_1", "content://media/external/audio/media/2"), SmartPlaylistEngine.evaluate(SmartPlaylistPreset.RECENT_30D, all, formats, now).map { it.id })
        assertEquals(2, SmartPlaylistEngine.evaluate(SmartPlaylistPreset.FORGOTTEN, all, formats, now).size)
    }

    @Test
    fun `drops downloads whose file is gone and finds FLAC without a FormatEntity`() {
        val now = LocalDateTime.of(2026, 12, 20, 12, 0)
        val present = makeSong("present", "Still Here", playMs = 10_000, downloaded = now.minusDays(1))
        val deleted = makeSong("deleted", "Deleted Outside", playMs = 90_000, downloaded = now.minusDays(1))
        val streamed = makeSong("streamed", "Never Downloaded", playMs = 50_000)
        val files =
            object : SmartPlaylistEngine.DeviceFiles {
                override fun isOnDevice(song: Song) = song.id == "present"

                override fun isFlacOnDevice(song: Song) = song.id == "present"
            }
        val all = listOf(present, deleted, streamed)

        assertEquals(
            listOf("streamed", "present"),
            SmartPlaylistEngine.evaluate(SmartPlaylistPreset.TOP_50, all, emptyMap(), now, files).map { it.id },
        )
        assertEquals(
            listOf("present"),
            SmartPlaylistEngine.evaluate(SmartPlaylistPreset.FLAC_OFFLINE, all, emptyMap(), now, files).map { it.id },
        )
        // Sem saber dos arquivos ainda, nada é tirado.
        assertEquals(3, SmartPlaylistEngine.evaluate(SmartPlaylistPreset.TOP_50, all, emptyMap(), now).size)
    }
}
