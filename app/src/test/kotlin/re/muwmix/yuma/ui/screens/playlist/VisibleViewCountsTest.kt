/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections

class VisibleViewCountsTest {
    @Test
    fun asksOnlyForTheSongsOnScreenAndOnlyOnce() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val counts =
            VisibleViewCounts(this) { id ->
                asked += id
                id.length
            }

        counts.request(listOf("aa", "bbb", "aa", ""))
        withTimeout(5_000) { counts.counts.first { it.size == 2 } }
        counts.request(listOf("bbb", "cccc"))
        withTimeout(5_000) { counts.counts.first { it.size == 3 } }

        assertEquals(mapOf("aa" to 2, "bbb" to 3, "cccc" to 4), counts.counts.value)
        assertEquals(listOf("aa", "bbb", "cccc"), asked.sorted())
    }

    @Test
    fun songsThatLeftTheScreenAreNotWaitedFor() = runBlocking {
        val never = CompletableDeferred<Int>()
        val counts = VisibleViewCounts(this) { id -> if (id == "gone") never.await() else 7 }

        counts.request(listOf("gone"))
        counts.request(listOf("here"))

        assertEquals(mapOf("here" to 7), withTimeout(5_000) { counts.counts.first { it.isNotEmpty() } })
    }
}
