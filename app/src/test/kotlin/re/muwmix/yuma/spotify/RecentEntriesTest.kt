/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RecentEntriesTest {
    @Test
    fun `the entry unused for longest leaves first`() {
        val entries = RecentEntries<Int>(2)
        entries["a"] = 1
        entries["b"] = 2
        entries["a"]
        entries["c"] = 3
        assertEquals(1, entries["a"])
        assertNull(entries["b"])
        assertEquals(3, entries["c"])
    }

    @Test
    fun `a queue longer than the limit keeps every track, also after another collection is opened`() {
        val entries = RecentEntries<Int>(10)
        entries.putAll((0 until 50).associateBy { "queue$it" })
        entries.putAll((0 until 20).associateBy { "other$it" })
        repeat(50) { assertNotNull(entries["queue$it"]) }
        repeat(20) { assertNotNull(entries["other$it"]) }
    }

    @Test
    fun `it stops growing`() {
        val entries = RecentEntries<Int>(10)
        repeat(1_000) { entries["id$it"] = it }
        assertEquals(10, (0 until 1_000).count { entries["id$it"] != null })
    }
}
