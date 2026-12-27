/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist

import androidx.collection.LruCache
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import re.muwmix.yuma.innertube.YouTube

/**
 * Reproduções das músicas que estão paradas na tela. Cada uma custa uma consulta à rede: pedir as da playlist
 * inteira ao abrir fazia centenas delas disputarem com as capas e redesenhava a lista a cada resposta.
 */
internal class VisibleViewCounts(
    private val scope: CoroutineScope,
    private val fetch: suspend (videoId: String) -> Int? = { YouTube.getMediaInfo(it).getOrNull()?.viewCount },
) {
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

    private var job: Job? = null

    /** A lista andou: o que ainda não tinha voltado das músicas que saíram da tela deixa de ser esperado. */
    fun request(videoIds: List<String>) {
        job?.cancel()
        val missing = videoIds.distinct().filter { it.isNotBlank() && it !in _counts.value }
        if (missing.isEmpty()) return
        job =
            scope.launch(Dispatchers.IO) {
                val permits = Semaphore(PARALLEL_REQUESTS)
                val found =
                    missing
                        .map { id -> async { permits.withPermit { countOf(id)?.let { id to it } } } }
                        .awaitAll()
                        .filterNotNull()
                // De uma vez só: a lista se redesenha uma vez, e não uma por música.
                if (found.isNotEmpty()) _counts.update { it + found }
            }
    }

    private suspend fun countOf(videoId: String): Int? =
        known.get(videoId) ?: fetch(videoId)?.takeIf { it >= 0 }?.also { known.put(videoId, it) }

    private companion object {
        const val PARALLEL_REQUESTS = 4
        const val MAX_KNOWN = 2_000

        /** Vale enquanto o app estiver aberto, em todas as playlists. */
        val known = LruCache<String, Int>(MAX_KNOWN)
    }
}

/** Avisa quais itens da lista ficaram na tela depois que ela para de rolar. */
@Composable
internal fun ItemsAtRestEffect(
    listState: LazyListState,
    onItemsShown: (keys: List<Any>) -> Unit,
) {
    val currentOnItemsShown by rememberUpdatedState(onItemsShown)
    LaunchedEffect(listState) {
        snapshotFlow {
            if (listState.isScrollInProgress) null else listState.layoutInfo.visibleItemsInfo.map { it.key }
        }.filterNotNull()
            .distinctUntilChanged()
            .collectLatest { keys ->
                delay(REST_MILLIS)
                currentOnItemsShown(keys)
            }
    }
}

private const val REST_MILLIS = 300L
