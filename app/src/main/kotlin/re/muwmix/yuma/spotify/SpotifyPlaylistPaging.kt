/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTrack

/**
 * Lê todas as páginas de uma playlist do Spotify.
 *
 * - O offset anda pelo número de itens que a página trouxe ([SpotifyPaging.rawItemCount]), não
 *   pelos que sobraram depois de descartar faixas removidas: assim nenhuma faixa é pulada.
 * - A leitura só termina quando chega ao total ou quando a página vem vazia. Página menor que o
 *   pedido não encerra (o servidor pode limitar o tamanho).
 * - Uma página que falha é tentada de novo algumas vezes; se continuar falhando, a exceção sobe,
 *   em vez de devolver só parte da playlist como se fosse ela inteira.
 */
internal object SpotifyPlaylistPaging {
    const val PAGE_SIZE = 100
    private const val PAGE_ATTEMPTS = 3
    private const val RETRY_DELAY_MS = 1_000L

    suspend fun readAll(
        pageSize: Int = PAGE_SIZE,
        retryDelayMs: Long = RETRY_DELAY_MS,
        page: suspend (offset: Int, limit: Int) -> SpotifyPaging<SpotifyPlaylistTrack>,
    ): List<SpotifyPlaylistTrack> {
        val items = ArrayList<SpotifyPlaylistTrack>()
        var offset = 0
        while (true) {
            val next = withRetry(retryDelayMs) { page(offset, pageSize) }
            val advanced = next.rawItemCount ?: next.items.size
            if (advanced <= 0) break
            items += next.items
            offset += advanced
            if (offset >= next.total) break
        }
        return items
    }

    private suspend fun <T> withRetry(
        retryDelayMs: Long,
        block: suspend () -> T,
    ): T {
        var attempt = 1
        while (true) {
            try {
                return block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (attempt >= PAGE_ATTEMPTS) throw error
                delay(retryDelayMs * attempt)
                attempt++
            }
        }
    }
}

/**
 * Se a leitura paginada que parou em [offset] chegou ao [total] informado pelo Spotify. Só uma lista
 * completa mostra o que saiu do Spotify; com leitura parcial, a sincronização não apaga nem descurte.
 * Itens lidos com total 0 são uma resposta sem o total: não confirmam que a lista acabou.
 */
internal fun isSpotifyListComplete(
    offset: Int,
    total: Int,
): Boolean = if (total <= 0) offset == 0 else offset >= total
