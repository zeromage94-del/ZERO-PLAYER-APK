/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadIndexMergeTest {
    @Test
    fun `stored downloads are added to the live ones`() {
        assertEquals(
            mapOf("a" to "stored", "b" to "live"),
            mergeIndexSnapshot(index = mapOf("a" to "stored"), live = mapOf("b" to "live"), removed = emptySet()),
        )
    }

    @Test
    fun `an event that came during the read is newer than the index`() {
        assertEquals(
            mapOf("a" to "completed"),
            mergeIndexSnapshot(index = mapOf("a" to "downloading"), live = mapOf("a" to "completed"), removed = emptySet()),
        )
    }

    @Test
    fun `a download removed during the read does not come back`() {
        assertEquals(
            mapOf("b" to "stored"),
            mergeIndexSnapshot(index = mapOf("a" to "stored", "b" to "stored"), live = emptyMap(), removed = setOf("a")),
        )
    }

    @Test
    fun `a download removed and started again is kept`() {
        assertEquals(
            mapOf("a" to "queued"),
            mergeIndexSnapshot(index = mapOf("a" to "stored"), live = mapOf("a" to "queued"), removed = setOf("a")),
        )
    }
}
