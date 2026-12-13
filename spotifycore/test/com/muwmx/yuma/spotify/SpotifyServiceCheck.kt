/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.spotify

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI

/**
 * Reads Spotify's public web player, which is where the app learns the current queries when Spotify
 * changes them. Needs no account. Runs only with ZP_SERVICE_CHECK=true.
 */
class SpotifyServiceCheck {
    @Before
    fun onlyWhenAsked() = assumeTrue(System.getenv("ZP_SERVICE_CHECK") == "true")

    @Test
    fun theQueriesTheAppReadsAreStillInTheWebPlayer() {
        val table = runBlocking { SpotifyHashDiscovery(fetch = ::fetch).discover() }
        assertNotNull("The web player page no longer lists its files", table)

        val missing = READS.filter { it !in table!!.hashes }
        val changed = READS.filter { table!!.hashes[it] != null && table.hashes[it] != SpotifyHashProvider.hardcodedHash(it) }
        println("Spotify check: build ${table!!.buildVersion}, ${table.hashes.size} queries, changed: $changed")

        assertEquals("Queries the app uses and Spotify no longer has", emptyList<String>(), missing)
    }

    private fun fetch(url: String): String {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", USER_AGENT)
        return connection.inputStream.use { it.readBytes().decodeToString() }
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
        val READS =
            listOf(
                "profileAttributes",
                "libraryV3",
                "fetchPlaylist",
                "fetchLibraryTracks",
                "searchDesktop",
                "queryArtistOverview",
                "getAlbum",
                "getTrack",
                "home",
            )
    }
}
