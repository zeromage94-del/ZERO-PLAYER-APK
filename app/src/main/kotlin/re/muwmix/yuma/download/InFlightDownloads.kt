package re.muwmix.yuma.download

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Uma faixa por vez, por [LibraryCheck.trackIdentity]: duas playlists/álbuns na fila com a mesma música
 * baixavam o mesmo arquivo ao mesmo tempo em pastas de álbum diferentes. O segundo worker espera o
 * primeiro e, se ele concluiu há pouco, aproveita o arquivo em vez de baixar outra cópia (o catálogo
 * de downloads só relê o MediaStore a cada poucos segundos, então ainda não o veria).
 */
internal class InFlightDownloads(
    private val clock: () -> Long = System::currentTimeMillis,
    private val reuseWindowMs: Long = REUSE_WINDOW_MS,
) {
    data class Finished(val bytes: Long, val ext: String, val durationSec: Int, val atMs: Long)

    private val locks = ConcurrentHashMap<String, Mutex>()
    private val finished = ConcurrentHashMap<String, Finished>()

    suspend fun <T> withTrack(key: String?, block: suspend () -> T): T {
        if (key == null) return block()
        val mutex = locks.computeIfAbsent(key) { Mutex() }
        return mutex.withLock { block() }
    }

    /** Arquivo concluído há menos de [reuseWindowMs] que atende ao pedido (FLAC sempre; MP3 só se MP3 foi pedido). */
    fun reusable(key: String?, durationSec: Int, wantsMp3: Boolean): Finished? {
        if (key == null) return null
        val done = finished[key] ?: return null
        if (clock() - done.atMs > reuseWindowMs) {
            finished.remove(key, done)
            return null
        }
        if (!LibraryCheck.durationsMatch(done.durationSec, durationSec)) return null
        return done.takeIf { it.ext == "flac" || (wantsMp3 && it.ext == "mp3") }
    }

    fun markFinished(key: String?, bytes: Long, ext: String, durationSec: Int) {
        if (key == null || (ext != "flac" && ext != "mp3")) return
        finished[key] = Finished(bytes, ext, durationSec, clock())
    }

    /** Arquivos apagados: nada concluído antes pode ser reaproveitado. */
    fun clear() {
        finished.clear()
    }

    companion object {
        const val REUSE_WINDOW_MS = 10 * 60_000L
        val shared = InFlightDownloads()
    }
}
