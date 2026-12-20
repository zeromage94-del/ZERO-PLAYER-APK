package re.muwmix.yuma.spotify

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTrack
import java.io.IOException

class SpotifyPlaylistPagingTest {
    private fun item(uid: String) = SpotifyPlaylistTrack(track = null, uid = uid)

    /** Página de [limit] itens a partir de [offset]; os índices em [dropped] vêm ilegíveis e são descartados. */
    private fun page(
        offset: Int,
        limit: Int,
        total: Int,
        dropped: Set<Int> = emptySet(),
    ): SpotifyPaging<SpotifyPlaylistTrack> {
        val raw = (offset until minOf(offset + limit, total)).toList()
        return SpotifyPaging(
            items = raw.filterNot { it in dropped }.map { item("t$it") },
            total = total,
            limit = limit,
            offset = offset,
            rawItemCount = raw.size,
        )
    }

    @Test
    fun aDroppedTrackDoesNotEndTheReadingEarly() =
        runTest {
            val offsets = mutableListOf<Int>()

            val items =
                SpotifyPlaylistPaging.readAll(pageSize = 100, retryDelayMs = 0) { offset, limit ->
                    offsets += offset
                    page(offset, limit, total = 313, dropped = setOf(5))
                }

            assertEquals(listOf(0, 100, 200, 300), offsets)
            assertEquals(312, items.size)
            assertEquals("t312", items.last().uid)
        }

    @Test
    fun aTransientFailureIsRetried() =
        runTest {
            var failures = 1

            val items =
                SpotifyPlaylistPaging.readAll(pageSize = 100, retryDelayMs = 0) { offset, limit ->
                    if (offset == 100 && failures-- > 0) throw IOException("429")
                    page(offset, limit, total = 150)
                }

            assertEquals(150, items.size)
        }

    @Test
    fun aPersistentFailureIsReportedInsteadOfAPartialList() =
        runTest {
            val error =
                runCatching {
                    SpotifyPlaylistPaging.readAll(pageSize = 100, retryDelayMs = 0) { offset, limit ->
                        if (offset == 100) throw IOException("offline")
                        page(offset, limit, total = 250)
                    }
                }.exceptionOrNull()

            assertTrue(error is IOException)
        }

    @Test
    fun aSmallerPageThanRequestedKeepsReading() =
        runTest {
            val items =
                SpotifyPlaylistPaging.readAll(pageSize = 100, retryDelayMs = 0) { offset, _ ->
                    page(offset, 50, total = 120)
                }

            assertEquals(120, items.size)
        }
}
