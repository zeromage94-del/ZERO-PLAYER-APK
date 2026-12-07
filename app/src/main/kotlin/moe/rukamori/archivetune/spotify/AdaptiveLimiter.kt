package moe.rukamori.archivetune.spotify

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Limite de buscas simultâneas que se ajusta sozinho às respostas do serviço.
 *
 * Começa em [initial]. A cada [growAfter] buscas seguidas sem erro sobe um (até [max]); qualquer
 * falha corta pela metade (até [min]) e aumenta a pausa entre buscas, para o serviço não começar a
 * recusar (HTTP 429). Nunca passa de [max]: o ganho de velocidade vem de usar a folga que existe,
 * não de martelar o serviço.
 */
class AdaptiveLimiter(
    private val min: Int,
    private val max: Int,
    initial: Int,
    private val growAfter: Int = 8,
    private val baseSpacingMs: Long = 150L,
    private val backoffSpacingMs: Long = 1_200L,
    private val pollMs: Long = 20L,
) {
    private val lock = Mutex()
    private var active = 0
    private var successStreak = 0

    @Volatile var limit: Int = initial.coerceIn(min, max)
        private set

    @Volatile var spacingMs: Long = baseSpacingMs
        private set

    suspend fun <T> withPermit(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            lock.withLock { active-- }
        }
    }

    private suspend fun acquire() {
        while (true) {
            val acquired = lock.withLock {
                if (active < limit) {
                    active++
                    true
                } else {
                    false
                }
            }
            if (acquired) return
            delay(pollMs)
        }
    }

    /** Resultado da busca que acabou de rodar: ajusta o limite para as próximas. */
    suspend fun report(success: Boolean) {
        lock.withLock {
            if (success) {
                successStreak++
                if (successStreak >= growAfter && limit < max) {
                    limit++
                    successStreak = 0
                }
                if (successStreak >= growAfter) spacingMs = baseSpacingMs
            } else {
                successStreak = 0
                limit = (limit / 2).coerceAtLeast(min)
                spacingMs = backoffSpacingMs
            }
        }
    }
}
