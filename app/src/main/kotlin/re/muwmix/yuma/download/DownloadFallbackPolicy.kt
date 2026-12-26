/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import re.muwmix.yuma.spotify.SpotifyPlaceholders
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
            FlacDownloader.FlacFailureReason.STORAGE_FULL,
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
    private const val BADGE_PREFIX = "badge_"
    private const val UNAVAILABLE_PREFIX = "unavail_"
    private const val ENTRY_TTL_MS = 6L * 60L * 60L * 1000L // 6 horas
    private const val UNAVAILABLE_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 dias

    private val fromQobuz = ConcurrentHashMap<String, Long>()
    private val fallbackBadges = ConcurrentHashMap<String, Boolean>()
    private val losslessUnavailable = ConcurrentHashMap<String, Long>()
    private val _badgeVersion = MutableStateFlow(0L)
    val badgeVersion: StateFlow<Long> = _badgeVersion.asStateFlow()

    /** Carrega o arquivo fora da thread principal, onde os avisos do DownloadManager o consultam depois. */
    fun warmUp(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).contains("")
        }
    }

    fun markFallbackToYouTube(
        youtubeId: String,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (youtubeId.isBlank()) return
        fromQobuz[youtubeId] = nowMs
        fallbackBadges[youtubeId] = true
        context?.let { ctx ->
            runCatching {
                ctx.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit {
                        putLong(youtubeId, nowMs)
                        putBoolean(BADGE_PREFIX + youtubeId, true)
                    }
            }
        }
        _badgeVersion.value = _badgeVersion.value + 1L
    }

    /** Todos os IDs atualmente marcados com selo de fallback automático (memória + disco). */
    fun allFallbackBadgeIds(context: Context? = null): Set<String> {
        val result = linkedSetOf<String>()
        fallbackBadges.forEach { (id, active) -> if (active) result += id }
        context?.let { ctx ->
            runCatching {
                val prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.all.forEach { (key, value) ->
                    if (key.startsWith(BADGE_PREFIX) && value == true) {
                        val id = key.removePrefix(BADGE_PREFIX)
                        if (id.isNotBlank()) {
                            fallbackBadges[id] = true
                            result += id
                        }
                    }
                }
            }
        }
        return result
    }

    /** Verdadeiro se esta faixa do YouTube Music chegou via fallback automático do Qobuz (para exibir selo na UI). */
    fun hasFallbackBadge(
        youtubeId: String,
        context: Context? = null,
    ): Boolean {
        if (youtubeId.isBlank()) return false
        fallbackBadges[youtubeId]?.let { return it }
        val persisted =
            context?.let { ctx ->
                runCatching {
                    ctx.applicationContext
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(BADGE_PREFIX + youtubeId, false)
                }.getOrDefault(false)
            } ?: false
        if (persisted) fallbackBadges[youtubeId] = true
        return persisted
    }

    fun clearBadge(
        youtubeId: String,
        context: Context? = null,
    ) {
        if (youtubeId.isBlank()) return
        fallbackBadges.remove(youtubeId)
        context?.let { ctx ->
            runCatching {
                val prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val key = BADGE_PREFIX + youtubeId
                if (prefs.contains(key)) prefs.edit { remove(key) }
            }
        }
        _badgeVersion.value = _badgeVersion.value + 1L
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

    /** Registra que a fonte lossless não tem esta faixa, evitando re-enfileirar na mesma playlist. */
    fun markLosslessUnavailable(
        songId: String?,
        title: String?,
        artist: String?,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val keys = unavailableKeys(songId, title, artist)
        if (keys.isEmpty()) return
        keys.forEach { losslessUnavailable[it] = nowMs }
        context?.let { ctx ->
            runCatching {
                ctx.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit {
                        keys.forEach { putLong(UNAVAILABLE_PREFIX + it, nowMs) }
                    }
            }
        }
    }

    /** Verdadeiro quando a faixa já foi tentada recentemente em lossless e não existe no catálogo. */
    fun isLosslessUnavailable(
        songId: String?,
        title: String?,
        artist: String?,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val keys = unavailableKeys(songId, title, artist)
        if (keys.isEmpty()) return false
        for (key in keys) {
            val memTs = losslessUnavailable[key]
            if (memTs != null) {
                if ((nowMs - memTs) in 0L..UNAVAILABLE_TTL_MS) return true
                losslessUnavailable.remove(key)
            }
        }
        val prefs =
            context?.let { ctx ->
                runCatching {
                    ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                }.getOrNull()
            } ?: return false
        for (key in keys) {
            val prefKey = UNAVAILABLE_PREFIX + key
            if (prefs.contains(prefKey)) {
                val ts = prefs.getLong(prefKey, 0L)
                if ((nowMs - ts) in 0L..UNAVAILABLE_TTL_MS) {
                    losslessUnavailable[key] = ts
                    return true
                }
                runCatching { prefs.edit { remove(prefKey) } }
            }
        }
        return false
    }

    /** Limpa a marca de indisponibilidade lossless (ao concluir um FLAC ou ao pedir upgrade manual). */
    fun clearLosslessUnavailable(
        songId: String?,
        title: String?,
        artist: String?,
        context: Context? = null,
    ) {
        val keys = unavailableKeys(songId, title, artist)
        if (keys.isEmpty()) return
        keys.forEach { losslessUnavailable.remove(it) }
        context?.let { ctx ->
            runCatching {
                val prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit {
                    keys.forEach { remove(UNAVAILABLE_PREFIX + it) }
                }
            }
        }
    }

    private fun unavailableKeys(
        songId: String?,
        title: String?,
        artist: String?,
    ): List<String> =
        buildList {
            songId?.trim()?.takeIf(String::isNotEmpty)?.let { add("id:$it") }
            if (!title.isNullOrBlank() && !artist.isNullOrBlank()) {
                LibraryCheck.trackIdentity(title, artist)?.let { add("track:$it") }
            }
        }

    internal fun resetForTest() {
        fromQobuz.clear()
        fallbackBadges.clear()
        losslessUnavailable.clear()
        _badgeVersion.value = _badgeVersion.value + 1L
    }
}
