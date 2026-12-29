/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lyrics.providers

import re.muwmix.yuma.lyrics.LyricsProvider

import android.content.Context
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.WatchEndpoint

object YouTubeLyricsProvider : LyricsProvider {
    override val name = "YouTube Music"

    private val youtubeVideoIdRegex = Regex("^[A-Za-z0-9_-]{11}$")

    override fun isEnabled(context: Context) = true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
    ): Result<String> =
        runCatching {
            // Evita chamar YouTube.next() com IDs Spotify (`spotify:...`) ou locais (`local_...`).
            if (!youtubeVideoIdRegex.matches(id)) {
                throw IllegalStateException("Lyrics unavailable (non-YouTube id)")
            }
            val nextResult = YouTube.next(WatchEndpoint(videoId = id)).getOrThrow()
            YouTube
                .lyrics(
                    endpoint =
                        nextResult.lyricsEndpoint
                            ?: throw IllegalStateException("Lyrics endpoint not found"),
                ).getOrThrow() ?: throw IllegalStateException("Lyrics unavailable")
        }

    override suspend fun getAllLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
        callback: (String) -> Unit,
    ) {
        getLyrics(id, title, artist, album, duration).onSuccess(callback)
    }
}
