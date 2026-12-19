package re.muwmix.yuma.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import re.muwmix.yuma.search.AddSearchHistoryUseCase

class SearchHistoryWriter(
    private val coroutineScope: CoroutineScope,
    private val addSearchHistoryUseCase: AddSearchHistoryUseCase?,
) {
    fun addSearchHistory(query: String) {
        coroutineScope.launch {
            addSearchHistoryUseCase?.invoke(query)
        }
    }
}
