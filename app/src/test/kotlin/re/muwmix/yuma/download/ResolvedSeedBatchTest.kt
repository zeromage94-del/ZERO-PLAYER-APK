package re.muwmix.yuma.download

import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import org.junit.Assert.assertEquals
import org.junit.Test

class ResolvedSeedBatchTest {
    private fun seed(id: String) =
        DownloadTrackSeed.Resolved(MediaMetadata(id = id, title = id, artists = emptyList(), duration = 100))

    @Test
    fun `only new tracks go to the batch insert and each one once`() {
        val seeds = listOf("a", "b", "a", "queued", "done", "c").map(::seed)
        val batch = SpotifyPlaylistDownload.resolvedToInsert(seeds, skippedIds = setOf("queued", "done"))
        assertEquals(listOf("a", "b", "c"), batch.map { it.id })
    }
}
