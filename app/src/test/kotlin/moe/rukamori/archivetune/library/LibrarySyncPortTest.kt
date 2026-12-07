package moe.rukamori.archivetune.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySyncPortTest {
    @Test
    fun `round trip export and import preserves pc schema compatibility`() {
        val favs =
            listOf(
                PortableSyncTrack(title = "Veridis Quo", artist = "Daft Punk", album = "Discovery", isrc = "GBDUW0000059"),
                PortableSyncTrack(title = "Veridis Quo", artist = "Daft Punk", album = "Discovery", isrc = "gbduw0000059"),
                PortableSyncTrack(title = "Nightcall", artist = "Kavinsky", album = "OutRun"),
            )
        val playlists =
            listOf(
                PortableSyncPlaylist(name = "Noite Synthwave", tracks = listOf(favs[0], favs[2])),
            )

        val json = LibrarySyncPort.exportJson(favorites = favs, playlists = playlists, exportedAtEpochSec = 1796650000L)
        assertTrue(json.contains("\"app\": \"ZeroMusicSync\""))
        assertTrue(json.contains("\"version\": 1"))

        val parsed = LibrarySyncPort.parseImportJson(json)
        assertEquals("android", parsed.source)
        assertEquals(2, parsed.favorites.size)
        assertEquals(1, parsed.playlists.size)
        assertEquals("Noite Synthwave", parsed.playlists.first().name)
    }

    @Test
    fun `non destructive merge keeps existing favorites and deduplicates incoming from pc`() {
        val existing =
            listOf(
                PortableSyncTrack(title = "Time", artist = "Pink Floyd", isrc = "GBN9Y1100076"),
            )
        val fromPcJson =
            """
            {
              "app": "ZeroMusicSync",
              "version": 1,
              "source": "pc",
              "exportedAt": 1796650100,
              "favorites": [
                {"title": "Time", "artist": "Pink Floyd", "album": "DSOTM", "isrc": "GBN9Y1100076", "url": ""},
                {"title": "Starboy", "artist": "The Weeknd", "album": "Starboy", "isrc": "USUG11600976", "url": ""}
              ],
              "playlists": []
            }
            """.trimIndent()

        val imported = LibrarySyncPort.parseImportJson(fromPcJson)
        assertEquals("pc", imported.source)
        val (merged, added) = LibrarySyncPort.mergeFavoritesNonDestructive(existing, imported.favorites)
        assertEquals(1, added)
        assertEquals(2, merged.size)
        assertEquals("Time", merged[0].title)
        assertEquals("Starboy", merged[1].title)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects incompatible json bundle`() {
        LibrarySyncPort.parseImportJson("""{"app":"OtherApp","version":1}""")
    }
}
