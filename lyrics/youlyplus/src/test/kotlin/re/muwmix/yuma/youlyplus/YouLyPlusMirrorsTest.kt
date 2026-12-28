package re.muwmix.yuma.youlyplus

import org.junit.Assert.assertTrue
import org.junit.Test

class YouLyPlusMirrorsTest {
    @Test
    fun brokenMirrorsAreNotQueried() {
        val broken = listOf("prjktla.my.id", "atomix.one", "lyricsplus-seven.vercel.app", "prjktla.workers.dev")
        assertTrue(YouLyPlus.baseUrls.isNotEmpty())
        assertTrue(YouLyPlus.baseUrls.none { url -> broken.any { it in url } })
        assertTrue(YouLyPlus.baseUrls.all { it.startsWith("https://") && it.endsWith("/") })
    }
}
