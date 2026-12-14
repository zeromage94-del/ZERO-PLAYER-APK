/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.content.Context
import androidx.core.content.edit
import moe.rukamori.archivetune.spotify.SpotifyPlaceholders
import java.util.concurrent.ConcurrentHashMap

/**
 * Regras puras para decidir quando um download que falhou em uma fonte (Qobuz ou YouTube Music)
 * deve ser baixado automaticamente pela outra fonte, sem criar loop infinito.
 */
object DownloadFallbackPolicy {
    fun shouldFallbackQobuzToYouTube(
        reason: FlacDownloader.FlacFailureReason,
        allowFallback: Boolean,
    ): Boolean {
        if (!allowFallback) return false
        return when (reason) {
            FlacDownloader.FlacFailureReason.SOURCE_UNAVAILABLE,
            FlacDownloader.FlacFailureReason.NETWORK_ERROR,
            FlacDownloader.FlacFailureReason.TIMEOUT,
            FlacDownloader.FlacFailureReason.INVALID_FORMAT,
            FlacDownloader.FlacFailureReason.CORRUPT_FILE,
            -> true

            FlacDownloader.FlacFailureReason.MISSING_INPUT,
            FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE,
            FlacDownloader.FlacFailureReason.WRITE_ERROR,
            FlacDownloader.FlacFailureReason.UNKNOWN,
            -> false
        }
    }

    fun shouldFallbackYouTubeToQobuz(
        reason: DownloadFailureReason,
        allowFallback: Boolean,
        qobuzEnabled: Boolean,
    ): Boolean {
        if (!allowFallback || !qobuzEnabled) return false
        return when (reason) {
            DownloadFailureReason.LOGIN_REQUIRED,
            DownloadFailureReason.ACCESS_DENIED,
            DownloadFailureReason.STREAM_FAILED,
            DownloadFailureReason.TIMED_OUT,
            DownloadFailureReason.RATE_LIMITED,
            DownloadFailureReason.MATCH_FAILED,
            -> true

            DownloadFailureReason.NO_CONNECTION,
            DownloadFailureReason.STORAGE_UNAVAILABLE,
            -> false
        }
    }

    /** Verdadeiro quando [songId] já é um videoId real do YouTube (não placeholder do Spotify nem faixa local). */
    fun isDirectYouTubeId(songId: String): Boolean =
        songId.isNotBlank() &&
            !SpotifyPlaceholders.isPlaceholder(songId) &&
            !songId.startsWith("local_") &&
            !songId.startsWith("sp_")
}

/**
 * Guarda anti-loop para downloads encaminhados do Qobuz para o YouTube Music:
 * se o download de fallback no YouTube também falhar, o [DownloadUtil] vê o marcador e não
 * devolve a faixa ao Qobuz. Persiste em SharedPreferences quando um [Context] está disponível
 * para sobreviver a reinícios do processo.
 */
object DownloadFallbackGuard {
    private const val PREFS_NAME = "download_fallback_guard"
    private const val ENTRY_TTL_MS = 6L * 60L * 60L * 1000L // 6 horas

    private val fromQobuz = ConcurrentHashMap<String, Long>()

    fun markFallbackToYouTube(
        youtubeId: String,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (youtubeId.isBlank()) return
        fromQobuz[youtubeId] = nowMs
        context?.let { ctx ->
            runCatching {
                ctx.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit { putLong(youtubeId, nowMs) }
            }
        }
    }

    fun consumeFallbackFromQobuz(
        youtubeId: String,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val memTs = fromQobuz.remove(youtubeId)
        val diskTs =
            context?.let { ctx ->
                runCatching {
                    val prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    if (prefs.contains(youtubeId)) {
                        val ts = prefs.getLong(youtubeId, 0L)
                        prefs.edit { remove(youtubeId) }
                        ts
                    } else {
                        null
                    }
                }.getOrNull()
            }
        val ts = memTs ?: diskTs ?: return false
        return (nowMs - ts) in 0L..ENTRY_TTL_MS
    }

    fun clear(
        youtubeId: String,
        context: Context? = null,
    ) {
        fromQobuz.remove(youtubeId)
        context?.let { ctx ->
            runCatching {
                val prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (prefs.contains(youtubeId)) prefs.edit { remove(youtubeId) }
            }
        }
    }

    internal fun resetForTest() {
        fromQobuz.clear()
    }
}
