package re.muwmix.yuma.download

import android.content.Context
import io.mockk.mockk
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.ui.combineSourceAndFormat
import re.muwmix.yuma.viewmodels.DownloadFormatFilter
import re.muwmix.yuma.viewmodels.groupQobuzByAlbum
import re.muwmix.yuma.viewmodels.matches
import re.muwmix.yuma.viewmodels.withoutQobuzCopies
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class QolFeaturesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        FlacBatchSummaryTracker.resetForTest()
    }

    @Test
    fun `combineSourceAndFormat removes duplicate FLAC prefix`() {
        assertEquals(
            "FLAC Offline · 16-bit / 44.1 kHz",
            combineSourceAndFormat("FLAC Offline", "FLAC · 16-bit / 44.1 kHz"),
        )
        assertEquals(
            "FLAC Offline · 24-bit / 96 kHz",
            combineSourceAndFormat("FLAC Offline", "FLAC | 24-bit / 96 kHz"),
        )
        assertEquals(
            "FLAC · 24-bit / 96 kHz",
            combineSourceAndFormat("FLAC", "FLAC · 24-bit / 96 kHz"),
        )
        assertEquals(
            "YouTube · OPUS · 160 kbps",
            combineSourceAndFormat("YouTube", "OPUS · 160 kbps"),
        )
        assertEquals("FLAC Offline", combineSourceAndFormat("FLAC Offline", ""))
    }

    @Test
    fun `FlacLyricsSidecar validates lyrics and writes lrc next to audio without overwriting`() {
        assertFalse(FlacLyricsSidecar.isUsefulLyrics(null))
        assertFalse(FlacLyricsSidecar.isUsefulLyrics(""))
        assertFalse(FlacLyricsSidecar.isUsefulLyrics("short"))
        assertFalse(FlacLyricsSidecar.isUsefulLyrics(LyricsEntity.LYRICS_NOT_FOUND))

        val lrc = "[00:12.30] Cheri Cheri Lady\n[00:16.00] Going through a motion"
        assertTrue(FlacLyricsSidecar.isUsefulLyrics(lrc))

        val folder = AlbumFolder.FileFolder(mockk<Context>(relaxed = true), tempFolder.root, writable = true)
        assertTrue(FlacLyricsSidecar.writeSidecar(folder, "01 - Cheri Cheri Lady", lrc))
        val out = File(tempFolder.root, "01 - Cheri Cheri Lady.lrc")
        assertTrue(out.exists())
        assertEquals(lrc, out.readText(Charsets.UTF_8))

        // Does not overwrite existing non-empty .lrc
        assertTrue(FlacLyricsSidecar.writeSidecar(folder, "01 - Cheri Cheri Lady", "[00:01.00] Different lyrics text here"))
        assertEquals(lrc, out.readText(Charsets.UTF_8))
    }

    @Test
    fun `HIRES_24BIT filter and groupQobuzByAlbum work cleanly`() {
        val hiRes = QobuzDownloadedItem("1", "Track A", "Artist 1", "Album Z", null, "FLAC 24-bit", 80_000_000L)
        val cd = QobuzDownloadedItem("2", "Track B", "Artist 1", "Album Z", null, "FLAC 16-bit", 25_000_000L)
        val mp3 = QobuzDownloadedItem("3", "Track C", "Artist 2", "", null, "MP3 320", 9_000_000L)

        assertTrue(hiRes.matches(DownloadFormatFilter.HIRES_24BIT, ""))
        assertFalse(cd.matches(DownloadFormatFilter.HIRES_24BIT, ""))
        assertFalse(mp3.matches(DownloadFormatFilter.HIRES_24BIT, ""))

        val groups = groupQobuzByAlbum(listOf(mp3, cd, hiRes))
        assertEquals(2, groups.size)
        // Sorted alphabetically: "Album Z" before "Singles"
        assertEquals("Album Z", groups[0].album)
        assertEquals(2, groups[0].tracks.size)
        assertEquals(105_000_000L, groups[0].totalBytes)
        assertEquals("FLAC 24-bit", groups[0].topBadge)

        assertEquals("Singles", groups[1].album)
        assertEquals(1, groups[1].tracks.size)
        assertEquals("MP3 320", groups[1].topBadge)
    }

    @Test
    fun `PlaylistDeltaCalculator detects new tracks only when playlist is partially offline`() {
        val none = PlaylistDeltaCalculator.compute(listOf("a", "b", "c"), emptySet())
        assertFalse(none.hasNewTracksToSync)
        assertEquals(3, none.missingCount)

        val all = PlaylistDeltaCalculator.compute(listOf("a", "b"), setOf("a", "b"))
        assertFalse(all.hasNewTracksToSync)
        assertEquals(0, all.missingCount)

        val partial = PlaylistDeltaCalculator.compute(listOf("a", "b", "c", "c"), setOf("a"))
        assertTrue(partial.hasNewTracksToSync)
        assertEquals(1, partial.downloadedCount)
        assertEquals(2, partial.missingCount)
        assertEquals(3, partial.totalCount)

        val spotifyDelta =
            PlaylistDeltaCalculator.computeWithAliases(
                trackIdGroups = listOf(
                    listOf("spotify:s1", "s1", "yt1"),
                    listOf("spotify:s2", "s2", "spotify:s2"),
                ),
                downloadedIds = setOf("yt1"),
            )
        assertTrue(spotifyDelta.hasNewTracksToSync)
        assertEquals(1, spotifyDelta.downloadedCount)
        assertEquals(1, spotifyDelta.missingCount)
    }

    @Test
    fun `FlacBatchSummaryTracker aggregates multi-track batch and resets when finished`() {
        // Single-track download does not trigger batch summary notification
        FlacBatchSummaryTracker.recordFlac(30_000_000L)
        assertNull(FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 0))

        // Multi-track batch stays pending while remainingQueued > 0
        FlacBatchSummaryTracker.recordFlac(500_000_000L)
        FlacBatchSummaryTracker.recordFlac(600_000_000L)
        FlacBatchSummaryTracker.recordYoutubeFallback()
        assertNull(FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 1))

        val summary = FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 0)
        assertNotNull(summary)
        assertEquals(2, summary!!.flacCount)
        assertEquals(0, summary.mp3Count)
        assertEquals(1, summary.fallbackYoutubeCount)
        assertEquals(0, summary.failedCount)
        assertEquals(1_100_000_000L, summary.totalBytes)

        val line =
            FlacBatchSummaryTracker.formatLine(
                summary = summary,
                flacLabel = { "$it in FLAC" },
                mp3Label = { "$it in MP3" },
                fallbackLabel = { "$it via YouTube (fallback)" },
                failedLabel = { "$it failed" },
                locale = Locale.US,
            )
        assertEquals("2 in FLAC · 1 via YouTube (fallback) · 1.02 GB", line)

        // Reset after consumption
        assertNull(FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 0))
    }

    @Test
    fun `qobuzBadge and resolvePlaybackSourceLabel always show FLAC Offline for local and downloaded files`() {
        assertEquals("FLAC 24-bit · Offline", qobuzBadge("flac", 24))
        assertEquals("FLAC 16-bit · Offline", qobuzBadge("flac", 16))
        assertEquals("FLAC Offline", qobuzBadge("flac", null))
        assertEquals("MP3 320 · Offline", qobuzBadge("mp3", null))

        val hiResItem = QobuzDownloadedItem("1", "Track A", "Artist", "Album", null, qobuzBadge("flac", 24), 50_000_000L)
        assertTrue(hiResItem.matches(DownloadFormatFilter.FLAC, ""))
        assertTrue(hiResItem.matches(DownloadFormatFilter.HIRES_24BIT, ""))
        assertFalse(hiResItem.matches(DownloadFormatFilter.MP3, ""))

        // Faixa local (pasta Offline) com playbackUrl=null e streaming em YouTube Music ainda mostra "FLAC Offline"
        val localFlacFormat =
            re.muwmix.yuma.db.entities.FormatEntity(
                id = "content://media/external/audio/media/42",
                itag = -1,
                mimeType = "audio/flac",
                codecs = "flac",
                bitrate = 0,
                sampleRate = 96000,
                contentLength = 40_000_000L,
                loudnessDb = null,
                playbackUrl = null,
                bitsPerSample = 24,
            )
        assertEquals(
            "FLAC Offline",
            re.muwmix.yuma.playback.resolvePlaybackSourceLabel(
                mediaId = "content://media/external/audio/media/42",
                isLocalSong = true,
                selectedSource = re.muwmix.yuma.constants.PlaybackSource.YT_MUSIC,
                actualSource = null,
                format = localFlacFormat,
                liveAudioFormat = null,
            ),
        )
        // Faixa órfã no disco (sem FormatEntity no banco) usando o liveAudioFormat do ExoPlayer
        assertEquals(
            "FLAC Offline",
            re.muwmix.yuma.playback.resolvePlaybackSourceLabel(
                mediaId = "content://media/external/audio/media/99",
                isLocalSong = false,
                selectedSource = re.muwmix.yuma.constants.PlaybackSource.YT_MUSIC,
                actualSource = null,
                format = null,
                liveAudioFormat = "FLAC · 24-bit / 96 kHz",
            ),
        )
        // Streaming online continua distinguindo FLAC, MP3 320, YouTube e fallback
        assertEquals(
            "YouTube · FLAC indisponível",
            re.muwmix.yuma.playback.resolvePlaybackSourceLabel(
                mediaId = "dQw4w9WgXcQ",
                isLocalSong = false,
                selectedSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                actualSource = re.muwmix.yuma.constants.PlaybackSource.YT_MUSIC,
                format = null,
                liveAudioFormat = "OPUS · 160 kbps",
            ),
        )
        val mp3StreamFormat =
            re.muwmix.yuma.db.entities.FormatEntity(
                id = "spotify:track1_FLAC",
                itag = 0,
                mimeType = "audio/mpeg",
                codecs = "mp3",
                bitrate = 320_000,
                sampleRate = 44_100,
                contentLength = 0L,
                loudnessDb = null,
                playbackUrl = "https://cdn.example.com/track.mp3",
            )
        assertEquals(
            "MP3 320",
            re.muwmix.yuma.playback.resolvePlaybackSourceLabel(
                mediaId = "spotify:track1",
                isLocalSong = false,
                selectedSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                actualSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                format = mp3StreamFormat,
                liveAudioFormat = "MP3 · 320 kbps",
            ),
        )
        assertEquals(
            "AAC 320",
            re.muwmix.yuma.playback.resolvePlaybackSourceLabel(
                mediaId = "spotify:track2",
                isLocalSong = false,
                selectedSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                actualSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                format = mp3StreamFormat.copy(mimeType = "audio/mp4", codecs = "m4a"),
                liveAudioFormat = null,
            ),
        )
        assertEquals(
            "OGG 320",
            re.muwmix.yuma.playback.resolvePlaybackSourceLabel(
                mediaId = "spotify:track3",
                isLocalSong = false,
                selectedSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                actualSource = re.muwmix.yuma.constants.PlaybackSource.FLAC,
                format = mp3StreamFormat.copy(mimeType = "audio/ogg", codecs = "ogg"),
                liveAudioFormat = null,
            ),
        )
        assertEquals("WAV Offline", qobuzBadge("wav", null))
        assertEquals("OPUS Offline", qobuzBadge("opus", null))
        assertEquals("AAC · Offline", qobuzBadge("m4a", null))
    }

    @Test
    fun `withoutQobuzCopies removes YouTube entry matching song prefix id so Downloads never double counts`() {
        val ytEntry =
            re.muwmix.yuma.downloads.DownloadEntryUiModel(
                id = "song:yt_123",
                title = "Different Spelling",
                supportingText = "Other Artist",
                thumbnailUrl = null,
                destinationRoute = null,
                playbackMetadata = null,
                durationSeconds = 210,
                songIds = listOf("yt_123"),
                totalCount = 1,
                modifiedAtMs = 1L,
                progress = 1f,
                percent = 100,
                speedBytesPerSecond = 0L,
                paused = false,
                failed = false,
                isCollection = false,
            )
        val model =
            re.muwmix.yuma.downloads.DownloadLibraryUiModel(
                downloadedSections = listOf(
                    re.muwmix.yuma.downloads.DownloadSectionUiModel(
                        mediaType = re.muwmix.yuma.downloads.DownloadMediaType.SONG,
                        entries = listOf(ytEntry),
                    ),
                ),
                progressSections = emptyList(),
            )
        val qobuzItem = QobuzDownloadedItem("yt_123", "Song Title", "Artist", "Album", null, qobuzBadge("flac", 16), 30_000_000L)
        val deduplicated = model.withoutQobuzCopies(listOf(qobuzItem))
        assertTrue(deduplicated.downloadedSections.isEmpty())
    }
}
