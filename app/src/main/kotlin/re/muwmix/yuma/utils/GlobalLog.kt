/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class LogEntry(
    val time: Long,
    val level: Int,
    val tag: String?,
    val message: String,
)

/**
 * Redacts credentials, tokens, cookies, API keys, and passwords from diagnostic logs
 * before they are stored in memory or exported.
 */
object LogSanitizer {
    private const val REDACTED = "[REDACTED]"

    private val patterns: List<Pair<Regex, String>> = listOf(
        // Authorization / Bearer tokens
        Regex("""(?i)(Authorization\s*[:=]\s*)(Bearer\s+|Basic\s+)?[^\s,;'"}\]]+""") to "$1$REDACTED",
        Regex("""(?i)\b(Bearer\s+)[A-Za-z0-9\-._~+/]+=*""") to "$1$REDACTED",
        // Custom auth headers (Qobuz, Spotify, Custom Relay)
        Regex("""(?i)(x-user-auth-token\s*[:=]\s*)[^\s,;'"}\]]+""") to "$1$REDACTED",
        Regex("""(?i)(x-api-key\s*[:=]\s*)[^\s,;'"}\]]+""") to "$1$REDACTED",
        Regex("""(?i)(Cookie\s*[:=]\s*)[^\r\n]+""") to "$1$REDACTED",
        Regex("""(?i)(Set-Cookie\s*[:=]\s*)[^\r\n]+""") to "$1$REDACTED",
        // Sensitive URL query parameters (Google/YouTube, Monochrome session, Qobuz signature)
        Regex("""(?i)([?&](?:cookies|po_token|gvs_token|request_sig|s)=)[^&\s"'<>)\]}]+""") to "$1$REDACTED",
        // OpenRouter keys (sk-or-v1-...) at any length, and Google API keys in URLs or alone
        Regex("""\bsk-or-v1-[A-Za-z0-9_-]+""") to REDACTED,
        Regex("""(?i)([?&]key=)[^&\s"'<>)\]}]+""") to "$1$REDACTED",
        Regex("""\bAIza[A-Za-z0-9_-]{10,}""") to REDACTED,
        // Spotify sp_dc cookie & other sk-... API keys
        Regex("""(?i)\b(sp_dc\s*[:=]\s*)[^\s;,'"&}\]]+""") to "$1$REDACTED",
        Regex("""\bsk-[A-Za-z0-9_-]{16,}\b""") to REDACTED,
        Regex("""\bgh[pousr]_[A-Za-z0-9]{16,}\b""") to REDACTED,
        // Generic key=value / JSON secrets
        Regex("""(?i)(["']?(?:access_token|refresh_token|id_token|auth_token|user_auth_token|api_key|apiKey|client_secret|password|passwd|secret|token)["']?\s*[:=]\s*["']?)[^\s,;'"&}\]]+""") to "$1$REDACTED",
    )

    fun sanitize(raw: String, maxLength: Int = 4000): String {
        if (raw.isEmpty()) return raw
        var out = raw
        for ((regex, replacement) in patterns) {
            out = regex.replace(out, replacement)
        }
        return if (out.length > maxLength) {
            out.take(maxLength) + "… [truncated]"
        } else {
            out
        }
    }
}

object GlobalLog {
    internal const val MAX_ENTRIES = 1000
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs = _logs.asStateFlow()

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)

    fun append(
        level: Int,
        tag: String?,
        message: String,
    ) {
        val safeMessage = LogSanitizer.sanitize(message)
        val entry = LogEntry(System.currentTimeMillis(), level, tag, safeMessage)
        val snapshot =
            synchronized(lock) {
                if (buffer.size >= MAX_ENTRIES) {
                    buffer.removeFirst()
                }
                buffer.addLast(entry)
                buffer.toList()
            }
        _logs.value = snapshot
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
        _logs.value = emptyList()
    }

    fun format(entry: LogEntry): String {
        val ts =
            Instant
                .ofEpochMilli(entry.time)
                .atZone(ZoneId.systemDefault())
                .format(timeFormatter)
        val lvl =
            when (entry.level) {
                android.util.Log.VERBOSE -> "V"
                android.util.Log.DEBUG -> "D"
                android.util.Log.INFO -> "I"
                android.util.Log.WARN -> "W"
                android.util.Log.ERROR -> "E"
                else -> "?"
            }
        val tag = entry.tag ?: ""
        return "[$ts] $lvl/$tag: ${LogSanitizer.sanitize(entry.message)}"
    }
}

/** Timber Tree that forwards sanitized logs to GlobalLog */
class GlobalLogTree : Timber.Tree() {
    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        try {
            val final = if (t != null) "$message\n$t" else message
            GlobalLog.append(priority, tag, final)
        } catch (_: Exception) {
            // swallow
        }
    }
}
