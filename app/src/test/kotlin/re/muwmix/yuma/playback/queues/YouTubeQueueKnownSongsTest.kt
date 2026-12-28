package re.muwmix.yuma.playback.queues

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.innertube.models.WatchEndpoint
import re.muwmix.yuma.models.MediaMetadata

/** When YouTube answers without the queue panel, the clicked song still plays. */
class YouTubeQueueKnownSongsTest {
    private val clicked =
        MediaMetadata(
            id = "clicked",
            title = "Clicked",
            artists = listOf(MediaMetadata.Artist(id = null, name = "Artist")),
            duration = 200,
        )

    @Before
    fun setup() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putBoolean(any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `a single song plays alone`() {
        val status = YouTubeQueue.radio(clicked).knownSongsStatus()

        assertEquals(listOf("clicked"), status?.items?.map { it.mediaId })
        assertEquals(0, status?.mediaItemIndex)
    }

    @Test
    fun `the songs on screen win over the clicked one alone`() {
        val onScreen = listOf("first", "clicked").map { MediaItem.Builder().setMediaId(it).build() }
        val queue =
            YouTubeQueue.playlist(
                endpoint = WatchEndpoint(videoId = "clicked"),
                preloadItem = clicked,
                fallbackItems = onScreen,
                fallbackStartIndex = 1,
            )

        assertEquals(listOf("first", "clicked"), queue.knownSongsStatus()?.items?.map { it.mediaId })
        assertEquals(1, queue.knownSongsStatus()?.mediaItemIndex)
    }

    @Test
    fun `nothing known leaves the error to the caller`() {
        assertNull(YouTubeQueue(WatchEndpoint(videoId = "clicked")).knownSongsStatus())
    }
}
