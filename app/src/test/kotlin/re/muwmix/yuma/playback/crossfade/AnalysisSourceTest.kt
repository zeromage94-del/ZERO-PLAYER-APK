/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.crossfade

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.muwmix.yuma.playback.engine.flacStreamCacheKey
import re.muwmix.yuma.playback.engine.ytStreamCacheKey
import java.util.TreeSet

class AnalysisSourceTest {
    private val yt = ytStreamCacheKey(ID)
    private val flac = flacStreamCacheKey(ID)

    /** A cache with [keys] stored; the ones in [partial] are missing their end. */
    private fun cache(vararg keys: String, partial: Set<String> = emptySet()): Cache = mockk {
        every { getCachedSpans(any()) } answers {
            TreeSet<CacheSpan>().apply { if (firstArg<String>() in keys) add(CacheSpan(firstArg(), 0L, 10L)) }
        }
        every { getContentMetadata(any()) } answers {
            val stored = firstArg<String>() in keys
            mockk<ContentMetadata> { every { get(any<String>(), any<Long>()) } returns if (stored) 100L else -1L }
        }
        every { isCached(any(), any(), any()) } answers { firstArg<String>() in keys && firstArg<String>() !in partial }
    }

    @Test
    fun `a streamed track is read from the player cache`() {
        val player = cache(yt)
        assertEquals(player to yt, findAnalysisSource(ID, cache(), player))
    }

    @Test
    fun `the download comes first, and its lossless copy before the other`() {
        val download = cache(yt, flac)
        assertEquals(download to flac, findAnalysisSource(ID, download, cache(yt, flac)))
        val ytDownload = cache(yt)
        assertEquals(ytDownload to yt, findAnalysisSource(ID, ytDownload, cache(flac)))
    }

    @Test
    fun `a track still being loaded is left alone`() {
        assertNull(findAnalysisSource(ID, cache(), cache(yt, partial = setOf(yt))))
        assertNull(findAnalysisSource(ID, cache(), cache()))
    }

    private companion object {
        const val ID = "dQw4w9WgXcQ"
    }
}
