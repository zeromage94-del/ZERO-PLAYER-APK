/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.utils.reportException

/** Quanto uma fonte pode demorar antes de a tela oferecer "Tentar novamente". */
internal const val SEARCH_TIMEOUT_MILLIS = 15_000L

/** Uma leva de resultados. [next] é nulo quando não há mais. */
internal data class SearchPage<out T>(
    val items: List<T>,
    val next: String? = null,
)

internal sealed interface SearchResults<out T> {
    data object Loading : SearchResults<Nothing>

    data object Failed : SearchResults<Nothing>

    data class Ready<out T>(
        val items: List<T>,
        val next: String? = null,
        val hasMoreFailed: Boolean = false,
    ) : SearchResults<T>
}

/**
 * Os resultados de uma fonte. Cada fonte carrega sozinha, com limite de tempo, e uma falha fica só nela:
 * as outras continuam na tela.
 */
internal class SearchPager<T>(
    private val scope: CoroutineScope,
    private val keyOf: (T) -> Any,
    private val timeoutMillis: Long = SEARCH_TIMEOUT_MILLIS,
    private val onError: (Throwable) -> Unit = ::reportException,
    private val load: suspend (next: String?) -> SearchPage<T>,
) {
    private val _results = MutableStateFlow<SearchResults<T>>(SearchResults.Loading)
    val results: StateFlow<SearchResults<T>> = _results.asStateFlow()

    private var job: Job? = null

    /** Carrega na primeira vez e depois de uma falha. Com resultados na tela não faz nada. */
    fun start() {
        if (job?.isActive == true || _results.value is SearchResults.Ready) return
        _results.value = SearchResults.Loading
        job =
            scope.launch {
                val page = attempt(null)
                _results.value =
                    if (page == null) SearchResults.Failed else SearchResults.Ready(page.items.distinctBy(keyOf), page.next)
            }
    }

    /** Busca a leva seguinte. Se falhar, o que já está na tela fica. */
    fun loadMore() {
        val shown = _results.value as? SearchResults.Ready ?: return
        val next = shown.next ?: return
        if (job?.isActive == true) return
        _results.value = shown.copy(hasMoreFailed = false)
        job =
            scope.launch {
                val page = attempt(next)
                _results.value =
                    if (page == null) {
                        shown.copy(hasMoreFailed = true)
                    } else {
                        SearchResults.Ready(
                            items = (shown.items + page.items).distinctBy(keyOf),
                            // Leva vazia ou que aponta para si mesma encerra a lista, senão a rolagem pediria sem parar.
                            next = page.next.takeIf { page.items.isNotEmpty() && it != next },
                        )
                    }
            }
    }

    /** Volta a internet: tenta de novo só o que tinha falhado. */
    fun retryIfFailed() {
        when (val current = _results.value) {
            SearchResults.Failed -> start()
            is SearchResults.Ready -> if (current.hasMoreFailed) loadMore()
            SearchResults.Loading -> Unit
        }
    }

    private suspend fun attempt(next: String?): SearchPage<T>? =
        try {
            withTimeout(timeoutMillis) { load(next) }
        } catch (_: CancellationException) {
            // Tempo esgotado também chega aqui. Só a tela fechada cancela de verdade; o resto vira falha, nunca esqueleto eterno.
            currentCoroutineContext().ensureActive()
            null
        } catch (e: Exception) {
            onError(e)
            null
        }
}
