package re.muwmix.yuma.artist

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.ArtistItemsContinuationPage
import java.io.IOException

class ArtistSongsLoaderTest {
    private fun song(
        id: Int,
        explicit: Boolean = false,
        artistId: String = "UC1",
    ) = SongItem(id = "s$id", title = "Song $id", artists = listOf(Artist("Name", artistId)), thumbnail = "", explicit = explicit)

    private suspend fun all(
        first: List<SongItem>,
        continuation: String?,
        hideExplicit: Boolean = false,
        blocked: Set<String> = emptySet(),
        next: suspend (String) -> ArtistItemsContinuationPage,
    ) = completeArtistSongs(first, continuation, hideExplicit, blocked, next).map { it.id }

    @Test
    fun `every page is read, once each song`() =
        runTest {
            val ids =
                all(listOf(song(1), song(2)), "a") { token ->
                    if (token == "a") {
                        ArtistItemsContinuationPage(listOf(song(2), song(3)), "b")
                    } else {
                        ArtistItemsContinuationPage(listOf(song(4)), null)
                    }
                }
            assertEquals(listOf("s1", "s2", "s3", "s4"), ids)
        }

    @Test
    fun `hidden songs and blocked artists stay out`() =
        runTest {
            val ids =
                all(listOf(song(1, explicit = true), song(2, artistId = "UCblocked"), song(3)), null, true, setOf("UCblocked")) {
                    error("no more pages")
                }
            assertEquals(listOf("s3"), ids)
        }

    @Test
    fun `a page that never ends stops`() =
        runTest {
            assertEquals(listOf("s1"), all(listOf(song(1)), "a") { ArtistItemsContinuationPage(listOf(song(1)), "a") })
            var id = 0
            val many = all(emptyList(), "0") { ArtistItemsContinuationPage(List(100) { song(id++) }, "${id + 1}") }
            assertEquals(MAX_ARTIST_SONGS, many.size)
        }

    @Test
    fun `a page that fails is not half a list`() {
        assertThrows(IOException::class.java) {
            runTest { all(listOf(song(1)), "a") { throw IOException("offline") } }
        }
    }
}
