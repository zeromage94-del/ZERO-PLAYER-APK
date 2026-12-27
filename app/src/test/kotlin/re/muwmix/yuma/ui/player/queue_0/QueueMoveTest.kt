package re.muwmix.yuma.ui.player.queue_0

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueMoveTest {
    private fun queue() = mutableListOf("a", "b", "c", "d", "e")

    @Test
    fun `moves an item down to the place of another`() {
        val queue = queue()
        assertTrue(queue.moveByKey("b", "d") { it })
        assertEquals(listOf("a", "c", "d", "b", "e"), queue)
    }

    @Test
    fun `moves an item up to the place of another`() {
        val queue = queue()
        assertTrue(queue.moveByKey("d", "a") { it })
        assertEquals(listOf("d", "a", "b", "c", "e"), queue)
    }

    @Test
    fun `the up next title is not a song and does not move anything`() {
        val queue = queue()
        assertFalse(queue.moveByKey("b", "queue_up_next") { it })
        assertFalse(queue.moveByKey("queue_up_next", "b") { it })
        assertEquals(queue(), queue)
    }

    @Test
    fun `the same place changes nothing`() {
        val queue = queue()
        assertFalse(queue.moveByKey("c", "c") { it })
        assertEquals(queue(), queue)
    }

    @Test
    fun `reaches the end of a queue of 500`() {
        val queue = (0 until 500).toMutableList()
        assertTrue(queue.moveByKey(0, 499) { it })
        assertEquals((1 until 500).toList() + 0, queue)
    }
}
