package moe.rukamori.archivetune.ui.screens.recap

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.UnknownHostException

class RecapGenresCacheTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        RecapGenres.clearMemoryCacheForTest()
    }

    private fun artist(name: String, playTimeMs: Long = 60_000L) =
        RecapArtist(
            id = "id_$name",
            name = name,
            thumbnailUrl = "https://img.example/$name.jpg",
            playTimeMs = playTimeMs,
            plays = 10,
            topSong = null,
        )

    @Test
    fun `disk cache survives memory clear and serves offline without network`() = runTest {
        val cacheFile = File(tempFolder.root, "recap_genres_cache.json")
        val t0 = 1_700_000_000_000L
        var networkCalls = 0
        val artists = listOf(artist("Daft Punk", 120_000L), artist("Pink Floyd", 60_000L))

        val initial =
            RecapGenres.sharesInternal(
                artists = artists,
                cacheFile = cacheFile,
                nowMs = t0,
                interLookupDelayMs = 0L,
                remoteFetcher = { name, _ ->
                    networkCalls++
                    when (name) {
                        "Daft Punk" -> "Electronic"
                        "Pink Floyd" -> "Rock"
                        else -> null
                    }
                },
            )

        assertEquals(2, networkCalls)
        assertEquals(2, initial.size)
        assertEquals("Electronic", initial[0].name)
        assertEquals("Rock", initial[1].name)
        assertTrue(cacheFile.exists())

        // Simulate app restart (clear in-memory cache) + offline (remoteFetcher throws)
        RecapGenres.clearMemoryCacheForTest()
        var offlineCalls = 0
        val offlineResult =
            RecapGenres.sharesInternal(
                artists = artists,
                cacheFile = cacheFile,
                nowMs = t0 + 1_000L,
                interLookupDelayMs = 0L,
                remoteFetcher = { _, _ ->
                    offlineCalls++
                    throw UnknownHostException("Offline")
                },
            )

        assertEquals(0, offlineCalls)
        assertEquals(2, offlineResult.size)
        assertEquals("Electronic", offlineResult[0].name)
        assertEquals("Rock", offlineResult[1].name)
    }

    @Test
    fun `disk cache expires entries older than 30 days TTL`() = runTest {
        val cacheFile = File(tempFolder.root, "recap_genres_ttl.json")
        val t0 = 1_700_000_000_000L
        val artists = listOf(artist("Radiohead", 90_000L))

        RecapGenres.sharesInternal(
            artists = artists,
            cacheFile = cacheFile,
            nowMs = t0,
            interLookupDelayMs = 0L,
            remoteFetcher = { _, _ -> "Alternative" },
        )

        RecapGenres.clearMemoryCacheForTest()
        var refreshedCalls = 0
        val after31Days = t0 + RecapGenres.CACHE_TTL_MS + 24L * 60L * 60L * 1000L
        val refreshed =
            RecapGenres.sharesInternal(
                artists = artists,
                cacheFile = cacheFile,
                nowMs = after31Days,
                interLookupDelayMs = 0L,
                remoteFetcher = { _, _ ->
                    refreshedCalls++
                    "Art Rock"
                },
            )

        assertEquals(1, refreshedCalls)
        assertEquals(1, refreshed.size)
        assertEquals("Art Rock", refreshed[0].name)
    }

    @Test
    fun `offline partial cache returns cached genres without failing Recap`() = runTest {
        val cacheFile = File(tempFolder.root, "recap_genres_partial.json")
        val t0 = 1_700_000_000_000L

        RecapGenres.sharesInternal(
            artists = listOf(artist("Nujabes", 100_000L)),
            cacheFile = cacheFile,
            nowMs = t0,
            interLookupDelayMs = 0L,
            remoteFetcher = { _, _ -> "Hip-Hop/Rap" },
        )

        RecapGenres.clearMemoryCacheForTest()
        var offlineAttempts = 0
        val result =
            RecapGenres.sharesInternal(
                artists = listOf(artist("Nujabes", 100_000L), artist("Unknown Artist 1", 50_000L), artist("Unknown Artist 2", 40_000L)),
                cacheFile = cacheFile,
                nowMs = t0 + 5_000L,
                interLookupDelayMs = 0L,
                remoteFetcher = { _, _ ->
                    offlineAttempts++
                    throw UnknownHostException("No internet")
                },
            )

        // Fails fast after first IOException so Recap does not hang on remaining uncached artists
        assertEquals(1, offlineAttempts)
        assertEquals(1, result.size)
        assertEquals("Hip-Hop/Rap", result[0].name)
    }
}
