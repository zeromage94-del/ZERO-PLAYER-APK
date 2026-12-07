package moe.rukamori.archivetune.lyrics.language

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiLyricsCacheTest {

    @Test
    fun storesAndReadsTranslatedLyricsPerLanguageOffline() {
        val root = Files.createTempDirectory("ai_lyrics_cache_test").toFile()
        try {
            val cache = AiLyricsDiskCache(root, maxEntries = 5)
            val src = "[00:01.00]Hello world\n[00:05.00]Music plays"
            assertNull(cache.get(src, "Portuguese"))

            cache.put(src, "Portuguese", "[00:01.00]Olá mundo\n[00:05.00]A música toca")
            assertEquals(
                "[00:01.00]Olá mundo\n[00:05.00]A música toca",
                cache.get(src, "portuguese"),
            )
            assertNull(cache.get(src, "Spanish"))
            assertNotEquals(cache.cacheKey(src, "Portuguese"), cache.cacheKey(src, "Spanish"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun prunesOldestEntriesBeyondMaxLimit() {
        val root = Files.createTempDirectory("ai_lyrics_prune_test").toFile()
        try {
            val cache = AiLyricsDiskCache(root, maxEntries = 2)
            cache.put("line 1", "PT", "linha 1")
            Thread.sleep(15)
            cache.put("line 2", "PT", "linha 2")
            Thread.sleep(15)
            cache.put("line 3", "PT", "linha 3")

            assertNull(cache.get("line 1", "PT"))
            assertEquals("linha 2", cache.get("line 2", "PT"))
            assertEquals("linha 3", cache.get("line 3", "PT"))
        } finally {
            root.deleteRecursively()
        }
    }
}
