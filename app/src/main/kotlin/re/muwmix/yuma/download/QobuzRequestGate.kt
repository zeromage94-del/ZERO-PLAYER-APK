/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/**
 * Portão das consultas de download ao Qobuz (busca + URL do arquivo).
 *
 * - Uma consulta por vez, com [minSpacingMs]..[maxSpacingMs] (+ jitter) entre o fim de uma e o
 *   começo da próxima: um lote de 200 faixas não vira uma rajada contra a API.
 * - Cada consulta tem teto de [callTimeoutMs]. A espera na fila não conta: antes o teto de 180 s
 *   incluía a fila de dezenas de workers e estourava aos montes.
 * - Circuit breaker: [breakAfter] problemas seguidos (timeout, exceção, resposta vazia lenta)
 *   abrem o portão por um tempo que dobra a cada nova falha (de [baseBackoffMs] até [maxBackoffMs]).
 *   Com o portão aberto a consulta nem sai: o worker reagenda em vez de cair para o YouTube Music.
 * - "Não está no catálogo" respondido rápido é [Outcome.Missing]: não é sinal de sobrecarga.
 */
internal class QobuzRequestGate(
    private val minSpacingMs: Long = 600L,
    private val maxSpacingMs: Long = 1_200L,
    private val callTimeoutMs: Long = 30_000L,
    private val breakAfter: Int = 3,
    private val baseBackoffMs: Long = 15_000L,
    private val maxBackoffMs: Long = 5 * 60_000L,
    /** Resposta vazia que demorou mais que isso conta como problema (fila de 429, rede travada). */
    private val slowMissMs: Long = 10_000L,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val spacing: (Long, Long) -> Long = { from, to -> if (to <= from) from else Random.nextLong(from, to + 1) },
) {
    sealed interface Outcome<out T> {
        data class Served<T>(val value: T) : Outcome<T>

        /** Respondeu rápido e sem nada: a faixa não está no catálogo ou o match foi recusado. */
        data object Missing : Outcome<Nothing>

        /** Timeout, erro, resposta lenta ou portão aberto: tentar de novo mais tarde. */
        data class Trouble(val reason: String) : Outcome<Nothing>
    }

    private val mutex = Mutex()
    private var lastCallEndAt = Long.MIN_VALUE
    private var consecutiveTrouble = 0
    private var trips = 0

    @Volatile
    var blockedUntil = 0L
        private set

    val isOpen: Boolean get() = clock() < blockedUntil

    suspend fun <T : Any> run(block: suspend () -> T?): Outcome<T> =
        mutex.withLock {
            val now = clock()
            if (now < blockedUntil) {
                return@withLock Outcome.Trouble("circuit open for ${blockedUntil - now} ms")
            }
            if (lastCallEndAt != Long.MIN_VALUE) {
                val wait = spacing(minSpacingMs, maxSpacingMs) - (now - lastCallEndAt)
                if (wait > 0L) delay(wait)
            }
            val startedAt = clock()
            val outcome: Outcome<T> =
                try {
                    val box = withTimeoutOrNull(callTimeoutMs) { Box(block()) }
                    when {
                        box == null -> Outcome.Trouble("timed out after $callTimeoutMs ms")
                        box.value != null -> Outcome.Served(box.value)
                        clock() - startedAt >= slowMissMs -> Outcome.Trouble("empty answer after ${clock() - startedAt} ms")
                        else -> Outcome.Missing
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Outcome.Trouble("${e.javaClass.simpleName}: ${e.message}")
                }
            lastCallEndAt = clock()
            record(outcome)
            outcome
        }

    /** Um 429/403/5xx visto fora do portão (no download dos bytes) também conta como problema. */
    suspend fun reportTrouble() {
        mutex.withLock { record(Outcome.Trouble("reported")) }
    }

    private fun record(outcome: Outcome<*>) {
        when (outcome) {
            is Outcome.Served -> {
                consecutiveTrouble = 0
                trips = 0
            }
            Outcome.Missing -> Unit
            is Outcome.Trouble -> {
                consecutiveTrouble++
                if (consecutiveTrouble >= breakAfter) {
                    val backoff = (baseBackoffMs shl trips.coerceAtMost(MAX_SHIFT)).coerceAtMost(maxBackoffMs)
                    blockedUntil = clock() + backoff
                    trips++
                    consecutiveTrouble = 0
                }
            }
        }
    }

    private class Box<T>(val value: T?)

    private companion object {
        const val MAX_SHIFT = 10
    }
}
