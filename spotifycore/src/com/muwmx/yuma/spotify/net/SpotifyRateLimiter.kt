/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.spotify.net

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Limitador compartilhado das chamadas ao Spotify:
 * - um 429 em qualquer chamada abre um cooldown global (todas esperam o `Retry-After`);
 * - no máximo [maxConcurrent] requisições simultâneas;
 * - sem `Retry-After`, backoff exponencial com jitter limitado.
 */
class SpotifyRateLimiter(
    maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    private val cooldownUntilMs = AtomicLong(0L)
    private val permits = Semaphore(maxConcurrent)

    fun cooldownRemainingMs(): Long = (cooldownUntilMs.get() - clock()).coerceAtLeast(0L)

    /** Suspende enquanto houver cooldown global ativo. */
    suspend fun awaitCooldown() {
        while (true) {
            val remaining = cooldownRemainingMs()
            if (remaining <= 0L) return
            sleeper(remaining)
        }
    }

    /** Executa [block] respeitando o cooldown global e o limite de concorrência. */
    suspend fun <T> withPermit(block: suspend () -> T): T {
        awaitCooldown()
        return permits.withPermit {
            awaitCooldown()
            block()
        }
    }

    /**
     * Registra um 429. Usa o `Retry-After` (segundos ou HTTP-date, teto de 60 s) ou,
     * na falta dele, backoff exponencial. Nunca encurta um cooldown já em andamento.
     * Devolve a espera aplicada, em ms.
     */
    fun register429(
        retryAfterHeader: String?,
        attempt: Int,
    ): Long {
        val now = clock()
        val waitMs = parseRetryAfterMs(retryAfterHeader, now) ?: backoffMs(attempt, random)
        val target = now + waitMs
        cooldownUntilMs.updateAndGet { current -> maxOf(current, target) }
        return waitMs
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT = 4
        const val MAX_RETRY_AFTER_MS = 60_000L
        private const val BASE_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 16_000L
        private const val MAX_JITTER_MS = 500L

        /** Instância global usada por todo o cliente Spotify do app. */
        val Global = SpotifyRateLimiter()

        /** `Retry-After` em segundos ou HTTP-date → ms (0..60 s). Null se ausente ou inválido. */
        fun parseRetryAfterMs(
            header: String?,
            nowMs: Long,
        ): Long? {
            val value = header?.trim().orEmpty()
            if (value.isEmpty()) return null
            value.toLongOrNull()?.let { seconds ->
                if (seconds < 0) return null
                return (seconds * 1000L).coerceAtMost(MAX_RETRY_AFTER_MS)
            }
            val dateMs =
                runCatching {
                    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                }.getOrNull() ?: return null
            return (dateMs - nowMs).coerceIn(0L, MAX_RETRY_AFTER_MS)
        }

        /** 1 s, 2 s, 4 s… até 16 s, mais jitter de até 500 ms. */
        fun backoffMs(
            attempt: Int,
            random: Random = Random.Default,
        ): Long {
            val exponent = attempt.coerceIn(0, 4)
            val base = (BASE_BACKOFF_MS shl exponent).coerceAtMost(MAX_BACKOFF_MS)
            return base + random.nextLong(0L, MAX_JITTER_MS + 1)
        }
    }
}
