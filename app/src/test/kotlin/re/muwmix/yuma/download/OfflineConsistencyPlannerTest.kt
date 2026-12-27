package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineConsistencyPlannerTest {

    @Test
    fun `detects orphaned offline records while preserving YouTube, local, FLAC, and MP3 tracks`() {
        val songs = listOf(
            OfflineCandidateSong(id = "yt_1", title = "Musica YouTube", isLocal = false),
            OfflineCandidateSong(id = "loc_1", title = "Musica Local", isLocal = true),
            OfflineCandidateSong(id = "q_flac", title = "Bohemian Rhapsody", isLocal = false),
            OfflineCandidateSong(id = "q_mp3", title = "Blinding Lights", isLocal = false),
            OfflineCandidateSong(id = "orphan_1", title = "Arquivo Apagado", isLocal = false),
            OfflineCandidateSong(id = "orphan_2", title = "Download Corrompido", isLocal = false),
        )

        val orphaned = OfflineConsistencyPlanner.findOrphanedDownloads(
            songsMarkedDownloaded = songs,
            completedYoutubeIds = setOf("yt_1"),
            healthyLocalTrackNames = listOf(
                "Bohemian Rhapsody.flac",
                "Blinding Lights.mp3",
            ),
        )

        assertEquals(listOf("orphan_1", "orphan_2"), orphaned.map { it.id })
    }

    @Test
    fun `returns empty list when all offline records are backed by valid files`() {
        val songs = listOf(
            OfflineCandidateSong(id = "s1", title = "Starboy (feat. Daft Punk)", isLocal = false),
        )
        val orphaned = OfflineConsistencyPlanner.findOrphanedDownloads(
            songsMarkedDownloaded = songs,
            completedYoutubeIds = emptySet(),
            healthyLocalTrackNames = listOf("Starboy.flac"),
        )
        assertTrue(orphaned.isEmpty())
    }

    @Test
    fun `every format the app saves keeps the mark`() {
        val songs = listOf("M4A", "OGG", "Apagada").map { OfflineCandidateSong(id = it, title = "Musica $it", isLocal = false) }

        val orphaned = OfflineConsistencyPlanner.findOrphanedDownloads(
            songsMarkedDownloaded = songs,
            completedYoutubeIds = emptySet(),
            healthyLocalTrackNames = listOf("Musica M4A.m4a", "Musica OGG.ogg", "Musica Apagada.txt"),
        )

        assertEquals(listOf("Apagada"), orphaned.map { it.id })
    }

    @Test
    fun `local songs whose file was deleted outside the app are found`() {
        val songs = listOf(
            OfflineCandidateSong(id = "content://media/external/audio/media/1", title = "Ainda Aqui", isLocal = true),
            OfflineCandidateSong(id = "content://media/external/audio/media/2", title = "Apagada", isLocal = true),
            OfflineCandidateSong(id = "local_hash_3", title = "Sem URI", isLocal = true),
            OfflineCandidateSong(id = "yt_4", title = "Do YouTube", isLocal = false),
        )
        val existing = setOf("content://media/external/audio/media/1")

        val missing = OfflineConsistencyPlanner.findMissingLocalSongs(songs) { it in existing }

        assertEquals(listOf("content://media/external/audio/media/2"), missing.map { it.id })
    }
}
