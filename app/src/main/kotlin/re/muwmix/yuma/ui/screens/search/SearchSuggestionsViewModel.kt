/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.request.delete
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.HideVideoKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.SearchHistory
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.models.filterVideo
import re.muwmix.yuma.utils.dataStore

private const val HISTORY_MATCHES = 3
private const val SUGGESTION_DEBOUNCE_MILLIS = 300L

@Immutable
internal data class SearchSuggestions(
    val history: List<SearchHistory> = emptyList(),
    val texts: List<String> = emptyList(),
    val items: List<YTItem> = emptyList(),
)

/** O que aparece enquanto se digita: buscas recentes e sugestões do YouTube Music. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
internal class SearchSuggestionsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) : ViewModel() {
        private val query = MutableStateFlow("")

        /** Fica na tela até a próxima resposta chegar, para a lista não piscar a cada letra. */
        private var lastAnswer = SearchSuggestions()

        val suggestions: StateFlow<SearchSuggestions> =
            query
                .debounce { if (it.isEmpty()) 0L else SUGGESTION_DEBOUNCE_MILLIS }
                .distinctUntilChanged()
                .flatMapLatest { text ->
                    if (text.isEmpty()) {
                        lastAnswer = SearchSuggestions()
                        database.searchHistory().map { SearchSuggestions(history = it) }
                    } else {
                        // As buscas recentes vêm do banco: não esperam a internet.
                        combine(database.searchHistory(text), answers(text)) { history, answer ->
                            val recent = history.take(HISTORY_MATCHES)
                            answer.copy(history = recent, texts = answer.texts.filter { found -> recent.none { it.query == found } })
                        }
                    }
                }.flowOn(Dispatchers.IO)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchSuggestions())

        private fun answers(text: String): Flow<SearchSuggestions> =
            flow {
                emit(lastAnswer)
                val found = YouTube.searchSuggestions(text).getOrNull() ?: return@flow
                val prefs = context.dataStore.data.first()
                lastAnswer =
                    SearchSuggestions(
                        texts = found.queries.distinct(),
                        items =
                            found.recommendedItems
                                .filterExplicit(prefs[HideExplicitKey] ?: false)
                                .filterVideo(prefs[HideVideoKey] ?: false)
                                .distinctBy { it.id },
                    )
                emit(lastAnswer)
            }

        fun updateQuery(text: String) {
            query.value = text.trim()
        }

        fun deleteHistory(entry: SearchHistory) {
            database.query { delete(entry) }
        }

        fun clearHistory() {
            database.query { clearSearchHistory() }
        }
    }
