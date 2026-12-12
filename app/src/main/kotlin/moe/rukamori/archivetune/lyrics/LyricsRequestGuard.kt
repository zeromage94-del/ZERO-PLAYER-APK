/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Pedidos iguais feitos ao mesmo tempo esperam a mesma busca. Ela roda em [scope]: se a tela que pediu
 * for fechada, a busca termina e serve quem vier depois, em vez de recomeçar do zero.
 */
internal class InFlightRequests<K : Any, V>(
    private val scope: CoroutineScope,
) {
    private val running = HashMap<K, Deferred<V>>()

    suspend fun await(
        key: K,
        fetch: suspend () -> V,
    ): V {
        val job =
            synchronized(running) {
                running[key] ?: scope.async { fetch() }.also { created ->
                    running[key] = created
                    created.invokeOnCompletion {
                        synchronized(running) { if (running[key] === created) running.remove(key) }
                    }
                }
            }
        return job.await()
    }

    /** Desvincula a busca em curso: o próximo pedido começa outra. Quem já espera recebe o resultado antigo. */
    fun forget(key: K) {
        synchronized(running) { running.remove(key) }
    }

    fun forgetAll() {
        synchronized(running) { running.clear() }
    }
}

/** Lembra por [ttlMs] quais chaves não têm resultado, para não repetir a busca a cada tela aberta. */
internal class NegativeCache<K : Any>(
    private val ttlMs: Long,
    private val maxEntries: Int,
    private val now: () -> Long,
) {
    private val expiresAt = LinkedHashMap<K, Long>()

    @Synchronized
    fun add(key: K) {
        expiresAt.remove(key)
        expiresAt[key] = now() + ttlMs
        while (expiresAt.size > maxEntries) expiresAt.remove(expiresAt.keys.first())
    }

    @Synchronized
    operator fun contains(key: K): Boolean {
        val deadline = expiresAt[key] ?: return false
        if (now() < deadline) return true
        expiresAt.remove(key)
        return false
    }

    @Synchronized
    fun remove(key: K) {
        expiresAt.remove(key)
    }

    @Synchronized
    fun clear() {
        expiresAt.clear()
    }
}
