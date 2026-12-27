/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TextFileCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keepsWhatWasWrittenUnderAnyName() {
        val cache = TextFileCache(folder.root)
        cache.write("playlist:VL/PL?x=1&é", "ação")

        assertEquals("ação", cache.read("playlist:VL/PL?x=1&é"))
        assertNull(cache.read("playlist:other"))
    }

    @Test
    fun writingAgainReplacesTheText() {
        val cache = TextFileCache(folder.root)
        cache.write("home", "old")
        cache.write("home", "new")

        assertEquals("new", cache.read("home"))
        assertEquals(1, folder.root.listFiles()?.size)
    }

    @Test
    fun dropsTheOldestWhenItIsFull() {
        val cache = TextFileCache(folder.root, maxFiles = 2)
        cache.write("a", "a")
        folder.root.listFiles()!!.forEach { it.setLastModified(1_000) }
        cache.write("b", "b")
        cache.write("c", "c")

        assertNull(cache.read("a"))
        assertEquals("b", cache.read("b"))
        assertEquals("c", cache.read("c"))
    }

    @Test
    fun aFolderThatCannotBeCreatedIsNotAnError() {
        val blocked = File(folder.newFile("file"), "inside")

        assertEquals(false, TextFileCache(blocked).write("a", "a"))
        assertNull(TextFileCache(blocked).read("a"))
    }
}
