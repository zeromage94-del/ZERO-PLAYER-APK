package moe.rukamori.archivetune.download

import moe.rukamori.archivetune.db.entities.SpotifyMatchEntity
import moe.rukamori.archivetune.spotify.models.SpotifyExternalIds
import moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum
import moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDownloadProgressStateTest {

    @Test
    fun `300-track playlist with 50 downloaded, 20 already queued, 230 remaining reports accurate progress and ETA`() {
        val trackedIds = (1..250).map { "song_$it" }
        val meta = trackedIds.associateWith { id -> TrackedDownloadMeta(id, "Faixa $id", "Artista", "Álbum") }
        val job = PlaylistDownloadJob(
            playlistId = "pl_300",
            format = PlaylistDownloadFormat.FLAC,
            total = 300,
            processed = 300,
            alreadyDownloaded = 50,
            alreadyQueued = 20,
            trackedIds = trackedIds,
            trackedMeta = meta,
            phase = PlaylistDownloadPhase.QUEUED,
            startedAtMs = 1_000L,
        )

        val states = buildMap<String, TrackDownloadSnapshot> {
            // 10 concluídas nesta sessão (30 MB cada)
            for (i in 1..10) {
                put("song_$i", TrackDownloadSnapshot("song_$i", "Faixa $i", TrackTransferState.SUCCEEDED, bytesDownloaded = 30_000_000L))
            }
            // 4 baixando em paralelo (metade baixada, 2 MB/s cada = 8 MB/s total)
            for (i in 11..14) {
                put(
                    "song_$i",
                    TrackDownloadSnapshot(
                        songId = "song_$i",
                        title = "Faixa $i",
                        state = TrackTransferState.DOWNLOADING,
                        bytesDownloaded = 15_000_000L,
                        bytesTotal = 30_000_000L,
                        speedBytesPerSec = 2_000_000L,
                    ),
                )
            }
            // 2 com falha
            put("song_15", TrackDownloadSnapshot("song_15", "Faixa 15", TrackTransferState.FAILED))
            put("song_16", TrackDownloadSnapshot("song_16", "Faixa 16", TrackTransferState.FAILED))
            // Demais 234 na fila
            for (i in 17..250) {
                put("song_$i", TrackDownloadSnapshot("song_$i", "Faixa $i", TrackTransferState.QUEUED))
            }
        }

        val snap = PlaylistDownloadProgressCalculator.compute(job, states)
        assertEquals(PlaylistOfflineStatus.DOWNLOADING, snap.status)
        assertEquals(300, snap.total)
        assertEquals(60, snap.totalCompleted) // 50 já baixadas + 10 concluídas
        assertEquals(4, snap.downloading)
        assertEquals(234, snap.queued)
        assertEquals(2, snap.failed)
        assertEquals(8_000_000L, snap.speedBytesPerSec)
        assertEquals(360_000_000L, snap.bytesTransferred) // 10*30M + 4*15M
        assertTrue(snap.canCancel)
        assertTrue(snap.canRetry)
        assertFalse(snap.canDismiss)
        assertEquals(listOf("song_15", "song_16"), snap.failedSongIds)
        assertNotNull(snap.estimatedRemainingSeconds)
        assertTrue(snap.estimatedRemainingSeconds!! > 0L)
        // Progresso = (60 + 4 * 0.5) / 300 = 62 / 300 ≈ 0.2067
        assertEquals(62f / 300f, snap.progressFraction, 0.001f)
    }

    @Test
    fun `all 7 playlist offline states are distinguished accurately`() {
        // 1. NOT_DOWNLOADED
        assertEquals(
            PlaylistOfflineStatus.NOT_DOWNLOADED,
            PlaylistDownloadProgressCalculator.resolveOfflineStatus(totalTracks = 50, offlineCount = 0, snapshot = null),
        )
        // 2. PROCESSING
        val processingJob = PlaylistDownloadJob("p1", PlaylistDownloadFormat.FLAC, total = 20, processed = 5, phase = PlaylistDownloadPhase.IDENTIFYING, startedAtMs = 1_000L)
        assertEquals(PlaylistOfflineStatus.PROCESSING, PlaylistDownloadProgressCalculator.compute(processingJob, emptyMap()).status)

        // 3. QUEUED
        val queuedJob = PlaylistDownloadJob("p2", PlaylistDownloadFormat.MP3_320, total = 2, processed = 2, trackedIds = listOf("a", "b"), phase = PlaylistDownloadPhase.QUEUED, startedAtMs = 1_000L)
        val queuedStates = mapOf(
            "a" to TrackDownloadSnapshot("a", "A", TrackTransferState.QUEUED),
            "b" to TrackDownloadSnapshot("b", "B", TrackTransferState.QUEUED),
        )
        assertEquals(PlaylistOfflineStatus.QUEUED, PlaylistDownloadProgressCalculator.compute(queuedJob, queuedStates).status)

        // 4. DOWNLOADING
        val dlStates = queuedStates + ("a" to TrackDownloadSnapshot("a", "A", TrackTransferState.DOWNLOADING, 1000, 2000, 500))
        assertEquals(PlaylistOfflineStatus.DOWNLOADING, PlaylistDownloadProgressCalculator.compute(queuedJob, dlStates).status)

        // 5. COMPLETED (only when ALL tracks are succeeded and 0 errors)
        val doneStates = mapOf(
            "a" to TrackDownloadSnapshot("a", "A", TrackTransferState.SUCCEEDED, 5_000_000),
            "b" to TrackDownloadSnapshot("b", "B", TrackTransferState.SUCCEEDED, 5_000_000),
        )
        val doneSnap = PlaylistDownloadProgressCalculator.compute(queuedJob, doneStates)
        assertEquals(PlaylistOfflineStatus.COMPLETED, doneSnap.status)
        assertTrue(doneSnap.canDismiss)
        assertFalse(doneSnap.canCancel)

        // 6. PARTIAL (1 ok, 1 failed)
        val partialStates = mapOf(
            "a" to TrackDownloadSnapshot("a", "A", TrackTransferState.SUCCEEDED, 5_000_000),
            "b" to TrackDownloadSnapshot("b", "B", TrackTransferState.FAILED),
        )
        assertEquals(PlaylistOfflineStatus.PARTIAL, PlaylistDownloadProgressCalculator.compute(queuedJob, partialStates).status)

        // 7. FAILED (0 ok, all failed)
        val failStates = mapOf(
            "a" to TrackDownloadSnapshot("a", "A", TrackTransferState.FAILED),
            "b" to TrackDownloadSnapshot("b", "B", TrackTransferState.FAILED),
        )
        assertEquals(PlaylistOfflineStatus.FAILED, PlaylistDownloadProgressCalculator.compute(queuedJob, failStates).status)
    }

    @Test
    fun `direct Qobuz shortcut reuses cached youtubeId when available and creates spotify placeholder with ISRC when uncached`() {
        val trackCached = SpotifyTrack(
            id = "4uLU6hMCjMI75M1A2tKUQC",
            name = "Never Gonna Give You Up",
            artists = listOf(SpotifySimpleArtist(id = "a1", name = "Rick Astley")),
            album = SpotifySimpleAlbum(id = "al1", name = "Whenever You Need Somebody"),
            durationMs = 213_000,
            explicit = false,
            externalIds = SpotifyExternalIds(isrc = "GBARL9300135"),
        )
        val cachedMatches = mapOf(
            "4uLU6hMCjMI75M1A2tKUQC" to SpotifyMatchEntity(
                spotifyId = "4uLU6hMCjMI75M1A2tKUQC",
                youtubeId = "dQw4w9WgXcQ",
                title = "Never Gonna Give You Up",
                artist = "Rick Astley",
                matchScore = 0.98,
                isrc = "GBARL9300135",
            ),
        )
        val metaCached = SpotifyPlaylistDownload.buildDirectQobuzMetadata(trackCached, cachedMatches)
        assertNotNull(metaCached)
        assertEquals("dQw4w9WgXcQ", metaCached!!.id)
        assertEquals("GBARL9300135", metaCached.isrc)
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", metaCached.spotifyTrackId)

        val trackUncached = SpotifyTrack(
            id = "7qiZfU4dY1lWllzX7mPBI3",
            name = "Shape of You",
            artists = listOf(SpotifySimpleArtist(id = "a2", name = "Ed Sheeran")),
            album = SpotifySimpleAlbum(id = "al2", name = "Divide"),
            durationMs = 233_712,
            explicit = false,
            externalIds = SpotifyExternalIds(isrc = "GBAHS1600463"),
        )
        val metaDirect = SpotifyPlaylistDownload.buildDirectQobuzMetadata(trackUncached, cachedMatches)
        assertNotNull(metaDirect)
        assertEquals("spotify:7qiZfU4dY1lWllzX7mPBI3", metaDirect!!.id)
        assertEquals("GBAHS1600463", metaDirect.isrc)
        assertEquals(233, metaDirect.duration)
        assertEquals("7qiZfU4dY1lWllzX7mPBI3", metaDirect.spotifyTrackId)
    }

    @Test
    fun `format helpers render readable speed, bytes, and ETA`() {
        assertNull(PlaylistDownloadProgressCalculator.formatEta(null))
        assertNull(PlaylistDownloadProgressCalculator.formatEta(0))
        assertEquals("~45s", PlaylistDownloadProgressCalculator.formatEta(45))
        assertEquals("~2m 05s", PlaylistDownloadProgressCalculator.formatEta(125))
        assertEquals("~1h 05m", PlaylistDownloadProgressCalculator.formatEta(3900))
        assertTrue(PlaylistDownloadProgressCalculator.formatBytes(1_500_000_000L).endsWith("GB"))
        assertTrue(PlaylistDownloadProgressCalculator.formatSpeed(5_242_880L).endsWith("MB/s"))
    }
}
