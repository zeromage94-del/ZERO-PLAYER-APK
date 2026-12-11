package moe.rukamori.archivetune.app.init

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeThumbnailFallbackTest {
    @Test
    fun maxresFallsBackToHqdefault() {
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            youTubeMaxresFallbackUrl("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg"),
        )
        assertEquals(
            "https://i9.ytimg.com/vi_webp/abc/hqdefault.webp?sqp=1",
            youTubeMaxresFallbackUrl("https://i9.ytimg.com/vi_webp/abc/maxresdefault.webp?sqp=1"),
        )
    }

    @Test
    fun otherUrlsHaveNoFallback() {
        assertNull(youTubeMaxresFallbackUrl("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"))
        assertNull(youTubeMaxresFallbackUrl("https://lh3.googleusercontent.com/abc=w544-h544"))
        assertNull(youTubeMaxresFallbackUrl("https://evil.example.com/vi/x/maxresdefault.jpg"))
    }
}
