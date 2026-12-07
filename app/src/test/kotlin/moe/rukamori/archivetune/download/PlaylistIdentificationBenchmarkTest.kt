package moe.rukamori.archivetune.download

import moe.rukamori.archivetune.db.entities.SpotifyMatchEntity
import moe.rukamori.archivetune.spotify.models.SpotifyExternalIds
import moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum
import moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Benchmark JVM (sem rede) do pipeline de preparação/identificação direta Spotify→Qobuz (ISRC)
 * e deduplicação para playlists de 10, 30, 50, 100, 200 e 300 faixas.
 */
class PlaylistIdentificationBenchmarkTest {

    @Test
    fun `direct Qobuz ISRC preparation scales cleanly from 10 to 300 tracks`() {
        val sizes = listOf(10, 30, 50, 100, 200, 300)
        for (size in sizes) {
            val tracks = (1..size).map { idx ->
                SpotifyTrack(
                    id = "spTrackId${idx.toString().padStart(12, '0')}",
                    name = "Track Title $idx",
                    artists = listOf(SpotifySimpleArtist(id = "art_$idx", name = "Artist $idx")),
                    album = SpotifySimpleAlbum(id = "alb_${idx / 10}", name = "Album ${idx / 10}"),
                    durationMs = 210_000 + (idx * 1000),
                    explicit = idx % 3 == 0,
                    externalIds = SpotifyExternalIds(isrc = "USRC126${idx.toString().padStart(5, '0')}"),
                )
            }
            // Metade já no cache do banco, metade nova via atalho ISRC direto
            val cached = tracks.take(size / 2).associate { t ->
                t.id to SpotifyMatchEntity(
                    spotifyId = t.id,
                    youtubeId = "yt_${t.id.takeLast(8)}",
                    title = t.name,
                    artist = t.artists.first().name,
                    matchScore = 0.96,
                    isrc = t.externalIds?.isrc,
                )
            }

            val t0 = System.nanoTime()
            val unique = tracks.distinctBy { it.id }
            val resolved = unique.mapNotNull { SpotifyPlaylistDownload.buildDirectQobuzMetadata(it, cached) }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0

            assertEquals(size, resolved.size)
            assertTrue("Expected direct preparation for $size tracks under 500ms, was ${elapsedMs}ms", elapsedMs < 500.0)
            println("BENCH_DIRECT_PREP tracks=$size elapsed_ms=${"%.2f".format(elapsedMs)} isrc_present=${resolved.count { !it.isrc.isNullOrBlank() }}")
        }
    }
}
