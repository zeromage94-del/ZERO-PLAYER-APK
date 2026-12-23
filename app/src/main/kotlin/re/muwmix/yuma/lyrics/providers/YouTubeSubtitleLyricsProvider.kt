/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lyrics.providers

import re.muwmix.yuma.lyrics.LyricsProvider

import android.content.Context
import re.muwmix.yuma.innertube.YouTube

object YouTubeSubtitleLyricsProvider : LyricsProvider {
    override val name = "YouTube Subtitle"

    override fun isEnabled(context: Context) = true

    /** Vídeos sem legenda (HTTP 400): não pergunta de novo nesta sessão do app. */
    private val unavailable: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
    ): Result<String> = transcript(id)

    override suspend fun getAllLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
        callback: (String) -> Unit,
    ) {
        transcript(id).onSuccess(callback)
    }

    private val youtubeVideoIdRegex = Regex("^[A-Za-z0-9_-]{11}$")

    private suspend fun transcript(id: String): Result<String> {
        // get_transcript exige um YouTube videoId de 11 caracteres (protobuf length=11).
        // IDs do Spotify (spotify:...), locais (content://...) ou vazios sempre geram HTTP 400.
        if (!youtubeVideoIdRegex.matches(id)) {
            return Result.failure(IllegalStateException("Transcript unavailable (non-YouTube id)"))
        }
        if (id in unavailable) return Result.failure(IllegalStateException("Transcript unavailable (cached)"))
        return YouTube.transcript(id).onFailure { error ->
            if (isHttp400(error)) unavailable += id
        }
    }

    private fun isHttp400(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(6).any { cause ->
            (cause as? re.muwmix.yuma.innertube.playback.TranscriptUnavailableException)?.status == 400
        }
}
