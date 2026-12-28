/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import re.muwmix.yuma.app.init.coverMemoryCeiling
import re.muwmix.yuma.ui.utils.resize

class CoverRequestTest {
    @Test
    fun theSameCoverInAnotherSizeIsRecognised() {
        val cover = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        val avatar = "https://yt3.ggpht.com/xyz=s88-c-k-c0x00ffffff-no-rj"
        val path = "https://lh3.googleusercontent.com/ytc/w60-h60/abc"

        assertEquals(coverIdentity(cover), coverIdentity(cover.resize(544, 544)))
        assertEquals(coverIdentity(avatar), coverIdentity(avatar.resize(200, 200)))
        assertEquals(coverIdentity(path), coverIdentity(path.resize(544, 544)))
        assertEquals(
            coverIdentity("https://i.ytimg.com/vi/ID1/hqdefault.jpg?sqp=a"),
            coverIdentity("https://i.ytimg.com/vi/ID1/maxresdefault.jpg"),
        )
    }

    @Test
    fun differentCoversAreNotMixed() {
        assertNotEquals(
            coverIdentity("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"),
            coverIdentity("https://lh3.googleusercontent.com/abd=w120-h120-l90-rj"),
        )
        assertNotEquals(
            coverIdentity("https://i.ytimg.com/vi/ID1/hqdefault.jpg"),
            coverIdentity("https://i.ytimg.com/vi/ID2/hqdefault.jpg"),
        )
        assertNotEquals(coverIdentity("https://i.scdn.co/image/a"), coverIdentity("https://i.scdn.co/image/b"))
    }

    @Test
    fun onlyPhonesWithMemoryToSpareKeepMoreCovers() {
        val mb = 1024L * 1024L
        assertEquals(36 * mb, coverMemoryCeiling(2_800 * mb))
        assertEquals(64 * mb, coverMemoryCeiling(5_600 * mb))
        assertEquals(112 * mb, coverMemoryCeiling(11_300 * mb))
    }

    @Test
    fun googleCdnResizeHonorsSmartCropOnParamUrls() {
        val cover = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-p-l90-rj", cover.resize(544, 544, smartCrop = true))
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-c-l90-rj", cover.resize(544, 544, smartCrop = false))
    }
}
