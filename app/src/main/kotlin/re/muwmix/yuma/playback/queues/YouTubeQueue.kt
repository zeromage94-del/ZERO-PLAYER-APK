/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.queues

import androidx.media3.common.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.WatchEndpoint
import re.muwmix.yuma.models.MediaMetadata
import timber.log.Timber

/**
 * [fallbackItems] are the songs the screen already shows (an online playlist, a charts section).
 * When `YouTube.next()` fails (expired session, `LOGIN_REQUIRED`, bad params) or brings back only
 * the clicked song, the queue plays them instead, so Next/Previous still work.
 */
class YouTubeQueue(
    internal var endpoint: WatchEndpoint,
    override val preloadItem: MediaMetadata? = null,
    internal val followAutomixPreview: Boolean = false,
    private val expandToFullQueueWhenAutoLoadMoreDisabled: Boolean = false,
    private val fallbackItems: List<MediaItem> = emptyList(),
    private val fallbackStartIndex: Int = 0,
    private val fallbackTitle: String? = null,
) : Queue {
    private var continuation: String? = null

    // Serializes page fetches. The transition-driven pagination and the
    // shuffle expansion loop can both request the next page; without this
    // lock both could read the same continuation and append it twice.
    private val pagingMutex = Mutex()

    override val isAutomaticStream: Boolean
        get() = followAutomixPreview || (endpoint.playlistId?.startsWith("RD") == true)

    override suspend fun getInitialStatus(): Queue.Status {
        val nextResult =
            try {
                withContext(IO) {
                    YouTube
                        .next(
                            endpoint = endpoint,
                            continuation = continuation,
                            followAutomixPreview = followAutomixPreview,
                        ).getOrThrow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val known = knownSongsStatus() ?: throw e
                Timber.tag(TAG).w(e, "YouTube.next failed; playing the %d song(s) already known", known.items.size)
                return known
            }
        val items = nextResult.items.map { it.toMediaItem() }
        if (items.size <= 1 && fallbackItems.size > 1) {
            Timber.tag(TAG).w("YouTube.next returned %d item(s); playing the %d songs already on screen", items.size, fallbackItems.size)
            return fallbackStatus()
        }
        // An answer without the queue panel has no songs: an empty status would stop the clicked song.
        if (items.isEmpty()) {
            knownSongsStatus()?.let { return it }
        }
        endpoint = nextResult.endpoint
        continuation = nextResult.continuation
        return Queue.Status(
            title = nextResult.title,
            items = items,
            mediaItemIndex = nextResult.currentIndex ?: 0,
            originRoute = endpoint.playlistId?.let { "online_playlist/$it" },
        )
    }

    /** What can play without YouTube's queue: the songs on screen or, failing that, the clicked one. */
    internal fun knownSongsStatus(): Queue.Status? {
        if (fallbackItems.size > 1) return fallbackStatus()
        val clicked = preloadItem ?: return null
        continuation = null
        return Queue.Status(title = fallbackTitle, items = listOf(clicked.toMediaItem()), mediaItemIndex = 0)
    }

    private fun fallbackStatus(): Queue.Status {
        // The on-screen list is the whole queue: no continuation to page from.
        continuation = null
        return Queue.Status(
            title = fallbackTitle,
            items = fallbackItems,
            mediaItemIndex = fallbackStartIndex.coerceIn(fallbackItems.indices),
            originRoute = endpoint.playlistId?.let { "online_playlist/$it" },
        )
    }

    override fun hasNextPage(): Boolean = continuation != null

    override fun shouldExpandToFullQueueWhenAutoLoadMoreDisabled(): Boolean = expandToFullQueueWhenAutoLoadMoreDisabled

    override suspend fun nextPage(): List<MediaItem> =
        pagingMutex.withLock {
            val nextResult =
                withContext(IO) {
                    YouTube
                        .next(
                            endpoint = endpoint,
                            continuation = continuation,
                            followAutomixPreview = followAutomixPreview,
                        ).getOrThrow()
                }
            endpoint = nextResult.endpoint
            continuation = nextResult.continuation
            nextResult.items.map { it.toMediaItem() }
        }

    companion object {
        private const val TAG = "YouTubeQueue"

        fun playlist(
            endpoint: WatchEndpoint,
            preloadItem: MediaMetadata? = null,
            fallbackItems: List<MediaItem> = emptyList(),
            fallbackStartIndex: Int = 0,
            fallbackTitle: String? = null,
        ) = YouTubeQueue(
            endpoint = endpoint,
            preloadItem = preloadItem,
            expandToFullQueueWhenAutoLoadMoreDisabled = true,
            fallbackItems = fallbackItems,
            fallbackStartIndex = fallbackStartIndex,
            fallbackTitle = fallbackTitle,
        )

        fun radio(song: MediaMetadata) =
            YouTubeQueue(
                endpoint = WatchEndpoint(videoId = song.id),
                preloadItem = song,
                followAutomixPreview = true,
            )
    }
}
