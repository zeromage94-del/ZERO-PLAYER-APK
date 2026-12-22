// Based on Mochy-Music (GPL-3.0) | Modified by MuwMix for Yuma (2026)

// RecapSnippetPlayer.kt
//
// The recap plays a bit of your top artist's song and your top song. It does that on its own small
// player, so the real queue is never touched: the recap pauses the main player when it opens and
// hands back to it when it closes.

package re.muwmix.yuma.ui.screens.recap

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.FlacDownloaderEntryPoint
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class RecapSnippetPlayer(private val context: Context, private val scope: CoroutineScope) {
    private data class ResolvedSnippet(
        val uri: Uri,
        val source: String,
    )

    private data class PooledPlayer(
        val exo: ExoPlayer,
        val failed: AtomicBoolean,
    )

    private var player: ExoPlayer? = null
    private var playingId: String? = null
    var currentSongId by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null
    private var fadeJob: Job? = null
    private var prewarmJob: Job? = null
    private var released = false
    private var retiring: Pair<ExoPlayer, Job>? = null
    private val streamUriCache = ConcurrentHashMap<String, ResolvedSnippet>()
    private val pool = LinkedHashMap<String, PooledPlayer>(4, 0.75f, true)
    private val prebufferJobs = mutableMapOf<String, Job>()

    private val _isMuted = mutableStateOf(false)
    val isMuted: Boolean get() = _isMuted.value

    fun setMuted(muted: Boolean) {
        if (_isMuted.value == muted) return
        _isMuted.value = muted
        val current = player ?: return
        fadeJob?.cancel()
        fadeJob = scope.launch {
            fade(current, to = if (muted) 0f else 1f, durationMs = 220L)
        }
    }

    /** Prewarms stream URIs for recap tracks on Dispatchers.IO in a single pass. */
    fun prewarm(songIds: List<String>) {
        if (released) return
        val distinctIds = songIds.distinct().filter { it.isNotBlank() && !streamUriCache.containsKey(it) }
        if (distinctIds.isEmpty()) return
        prewarmJob?.cancel()
        prewarmJob = scope.launch(Dispatchers.IO) {
            for (songId in distinctIds) {
                if (released) break
                if (streamUriCache.containsKey(songId)) continue
                resolveStreamUri(songId)
            }
        }
    }

    /**
     * Pre-buffers up to [MAX_POOL_SIZE] prepared ExoPlayer instances at zero volume,
     * seeked to the highlight offset once ready, evicting the oldest unused entry if needed.
     */
    fun prebuffer(songIds: List<String>) {
        if (released) return
        val targets = songIds.distinct().filter { it.isNotBlank() }.take(MAX_POOL_SIZE)
        for (songId in targets) {
            if (songId == playingId || pool.containsKey(songId) || prebufferJobs.containsKey(songId)) {
                pool[songId] // touch LRU order if already pooled
                continue
            }
            prebufferJobs[songId] = scope.launch {
                try {
                    val resolved = resolveStreamUri(songId) ?: return@launch
                    if (released || songId == playingId || pool.containsKey(songId)) return@launch
                    val failed = AtomicBoolean(false)
                    val exo = buildPreparedPlayer(resolved.uri, songId, failed)
                    val pooled = PooledPlayer(exo, failed)
                    putInPool(songId, pooled)
                    val ready = seekToHighlightWhenReady(exo, failed)
                    if (!ready || released) {
                        if (pool.remove(songId) === pooled) {
                            exo.release()
                        }
                    }
                } finally {
                    prebufferJobs.remove(songId)
                }
            }
        }
    }

    /** Starts [songId] from a mid-track highlight, fading in. Anything already playing crossfades out. */
    fun play(songId: String, fadeInMs: Long = 700L) {
        if (released || songId == playingId) return
        playingId = songId
        currentSongId = songId
        val previous = player
        player = null
        job?.cancel()
        fadeJob?.cancel()
        previous?.let { retire(it, 500L) }

        prebufferJobs.remove(songId)?.cancel()
        val pooled = pool.remove(songId)?.takeIf { p ->
            val healthy = !p.failed.get() &&
                p.exo.playerError == null &&
                p.exo.playbackState != Player.STATE_ENDED &&
                p.exo.playbackState != Player.STATE_IDLE
            if (!healthy) {
                p.exo.release()
            }
            healthy
        }

        job = scope.launch {
            val failed = pooled?.failed ?: AtomicBoolean(false)
            val exo = if (pooled != null) {
                pooled.exo
            } else {
                val resolved = resolveStreamUri(songId)
                if (resolved == null) {
                    Timber.tag(TAG).w("No playable audio resolved for recap songId=%s", songId)
                    if (playingId == songId) playingId = null
                    return@launch
                }
                if (released || playingId != songId) return@launch
                Timber.tag(TAG).i("Playing recap snippet songId=%s source=%s", songId, resolved.source)
                buildPreparedPlayer(resolved.uri, songId, failed)
            }
            player = exo
            if (exo.playbackState != Player.STATE_READY) {
                val ready = seekToHighlightWhenReady(exo, failed)
                if (!ready) {
                    Timber.tag(TAG).w("Recap snippet failed to reach STATE_READY for songId=%s", songId)
                    if (player === exo) player = null
                    if (playingId == songId) playingId = null
                    exo.release()
                    return@launch
                }
            }
            if (released || playingId != songId) return@launch
            exo.volume = 0f
            exo.playWhenReady = true
            val started = withTimeoutOrNull(4_000L) {
                while (!exo.isPlaying && !failed.get()) delay(40L)
                exo.isPlaying
            } ?: false
            if (!started) {
                Timber.tag(TAG).w("Recap snippet timed out starting playback for songId=%s", songId)
                if (player === exo) player = null
                if (playingId == songId) playingId = null
                exo.release()
                return@launch
            }
            if (!isMuted) {
                fadeJob = scope.launch { fade(exo, to = 1f, durationMs = fadeInMs) }
            }
        }
    }

    /** Fades whatever is playing out and releases pooled players. */
    fun stop(fadeOutMs: Long = 900L) {
        playingId = null
        currentSongId = null
        job?.cancel()
        fadeJob?.cancel()
        clearPool()
        val current = player ?: return
        player = null
        retire(current, fadeOutMs)
    }

    // its own coroutine, so a play() right after can't cancel the fade and leak the player
    private fun retire(p: ExoPlayer, fadeOutMs: Long) {
        // Toques rápidos entre histórias: só um trecho sai em fade por vez. O anterior para na hora,
        // senão 3 ou mais prévias tocavam juntas.
        retiring?.let { (oldPlayer, oldJob) ->
            oldJob.cancel()
            runCatching { oldPlayer.volume = 0f }
            runCatching { oldPlayer.release() }
        }
        val fadeOut = scope.launch {
            try {
                fade(p, to = 0f, durationMs = fadeOutMs)
            } finally {
                runCatching { p.release() }
                if (retiring?.first === p) retiring = null
            }
        }
        retiring = p to fadeOut
    }

    fun release() {
        released = true
        playingId = null
        currentSongId = null
        prewarmJob?.cancel()
        job?.cancel()
        fadeJob?.cancel()
        clearPool()
        streamUriCache.clear()
        retiring?.let { (oldPlayer, oldJob) ->
            oldJob.cancel()
            runCatching { oldPlayer.release() }
        }
        retiring = null
        player?.release()
        player = null
    }

    private suspend fun resolveStreamUri(songId: String): ResolvedSnippet? {
        streamUriCache[songId]?.let { return it }
        val resolved = withContext(Dispatchers.IO) {
            val entryPoint = runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    FlacDownloaderEntryPoint::class.java,
                )
            }.getOrNull()

            val song = runCatching {
                entryPoint?.database()?.song(songId)?.firstOrNull()
            }.getOrNull()

            // Tier 1: URI ou caminho local direto no songId (content://, file:// ou caminho no disco)
            val directLocalUri = when {
                songId.startsWith("content://") || songId.startsWith("file://") -> Uri.parse(songId)
                songId.startsWith("/") && File(songId).let { it.exists() && it.length() > 0L } -> Uri.fromFile(File(songId))
                else -> null
            }
            if (directLocalUri != null) {
                return@withContext ResolvedSnippet(directLocalUri, "local_uri")
            }

            // Tier 2: Local-First — FLAC ou MP3 já baixado íntegro no armazenamento
            if (song != null) {
                val artistStr = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
                val albumStr = song.song.albumName.orEmpty()
                val localAudio = runCatching {
                    FlacDownloader.findHealthyLocalAudio(
                        context = context,
                        title = song.song.title,
                        artist = artistStr,
                        album = albumStr,
                    )
                }.getOrNull()
                if (localAudio != null) {
                    return@withContext ResolvedSnippet(localAudio.uri, "local_${localAudio.codec}")
                }
            }

            // Tier 3: YouTube Music (pula IDs virtuais sp_ / local_ / spotify: que nunca existem no YT)
            val isNonYoutubeId = songId.startsWith("sp_") || songId.startsWith("local_") || SpotifyPlaceholders.isPlaceholder(songId)
            if (!isNonYoutubeId) {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val ytUrl = try {
                    YTPlayerUtils.playerResponseForPlayback(
                        videoId = songId,
                        audioQuality = AudioQuality.AUTO,
                        connectivityManager = cm,
                    ).getOrNull()?.streamUrl
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Timber.tag(TAG).w(t, "YouTube resolve failed for recap songId=%s", songId)
                    null
                }
                if (!ytUrl.isNullOrBlank()) {
                    return@withContext ResolvedSnippet(Uri.parse(ytUrl), "youtube")
                }
            }

            // Tier 4: Fallback Lossless / Qobuz para faixas do Spotify ou vídeos YT indisponíveis
            // (só com o streaming em FLAC ligado; desligado, segue para a busca no YouTube).
            val flacStreaming = context.dataStore.getAsync(PlaybackSourceKey, PlaybackSource.YT_MUSIC.name) == PlaybackSource.FLAC.name
            if (flacStreaming && song != null && entryPoint != null) {
                val flacUrl = try {
                    entryPoint.losslessStreamResolver().resolve(song, FlacQuality.CD)?.url
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Timber.tag(TAG).w(t, "Lossless fallback failed for recap songId=%s", songId)
                    null
                }
                if (!flacUrl.isNullOrBlank()) {
                    return@withContext ResolvedSnippet(Uri.parse(flacUrl), "lossless_fallback")
                }
            }

            // Tier 5: Fallback por busca no YouTube Music (título + artista) para faixas sp_/locais sem Qobuz
            if (song != null) {
                val primaryArtist = song.artists.firstOrNull { it.name.isNotBlank() }?.name.orEmpty()
                val cleanTitle = song.song.title
                    .replace(Regex("""\s*[\(\[].*?[\)\]]"""), "")
                    .trim()
                    .ifBlank { song.song.title }
                val searchQuery = "$cleanTitle $primaryArtist".trim()
                if (searchQuery.isNotBlank()) {
                    val matchedVideoId = try {
                        YouTube.search(
                            query = searchQuery,
                            filter = YouTube.SearchFilter.FILTER_SONG,
                        ).getOrNull()?.items?.filterIsInstance<SongItem>()?.firstOrNull()?.id
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Timber.tag(TAG).w(t, "YouTube search fallback failed for recap songId=%s", songId)
                        null
                    }
                    if (!matchedVideoId.isNullOrBlank()) {
                        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                        val searchedUrl = try {
                            YTPlayerUtils.playerResponseForPlayback(
                                videoId = matchedVideoId,
                                audioQuality = AudioQuality.AUTO,
                                connectivityManager = cm,
                            ).getOrNull()?.streamUrl
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            null
                        }
                        if (!searchedUrl.isNullOrBlank()) {
                            return@withContext ResolvedSnippet(Uri.parse(searchedUrl), "youtube_search")
                        }
                    }
                }
            }

            null
        }
        if (resolved != null) {
            streamUriCache[songId] = resolved
        }
        return resolved
    }

    private fun buildPreparedPlayer(
        uri: Uri,
        songId: String,
        failed: AtomicBoolean,
    ): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(RECAP_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        // DefaultDataSource suporta file://, content:// (arquivos locais/FLAC offline) e http(s)://
        val dataSourceFactory = DefaultDataSource.Factory(context, http)
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                addListener(
                    object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            failed.set(true)
                            Timber.tag(TAG).w(
                                error,
                                "ExoPlayer error in recap snippet songId=%s code=%s",
                                songId,
                                error.errorCodeName,
                            )
                        }
                    },
                )
                // no focus request: the main player is already paused, and taking focus
                // from it would stop it from resuming when the recap hands back
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    false,
                )
                volume = 0f
                repeatMode = Player.REPEAT_MODE_OFF
                setMediaItem(MediaItem.fromUri(uri))
                playWhenReady = false
                prepare()
            }
    }

    private suspend fun seekToHighlightWhenReady(exo: ExoPlayer, failed: AtomicBoolean): Boolean {
        val ready = withTimeoutOrNull(8_000L) {
            while (exo.playbackState != Player.STATE_READY && !failed.get()) delay(40L)
            exo.playbackState == Player.STATE_READY && !failed.get()
        } ?: false
        if (!ready) return false
        val duration = exo.duration
        if (duration > 0L) {
            val ratio = if (duration < 60_000L) 0.20f else 0.35f
            exo.seekTo((duration * ratio).toLong())
        }
        return true
    }

    private fun putInPool(songId: String, pooled: PooledPlayer) {
        pool[songId] = pooled
        while (pool.size > MAX_POOL_SIZE) {
            val eldest = pool.entries.firstOrNull() ?: break
            pool.remove(eldest.key)
            eldest.value.exo.release()
        }
    }

    private fun clearPool() {
        prebufferJobs.values.forEach { it.cancel() }
        prebufferJobs.clear()
        pool.values.forEach { it.exo.release() }
        pool.clear()
    }

    private companion object {
        const val TAG = "RecapSnippetPlayer"
        const val MAX_POOL_SIZE = 3
        const val RECAP_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private suspend fun fade(p: ExoPlayer, to: Float, durationMs: Long) {
        val from = p.volume
        val steps = (durationMs / 16L).coerceAtLeast(1L)
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            // ears hear loudness logarithmically: a squared ramp sounds even
            val eased = if (to > from) t * t else 1f - (1f - t) * (1f - t)
            p.volume = from + (to - from) * eased
            delay(16L)
        }
        p.volume = to
    }
}
