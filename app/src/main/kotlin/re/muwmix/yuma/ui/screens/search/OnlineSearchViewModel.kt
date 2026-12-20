/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.aicontentfilter.FilterAiContentUseCase
import re.muwmix.yuma.aicontentfilter.LoadAiContentFilterPolicyUseCase
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.HideVideoKey
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_ALBUM
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_ARTIST
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_COMMUNITY_PLAYLIST
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_FEATURED_PLAYLIST
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_SONG
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_VIDEO
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.models.filterVideo
import re.muwmix.yuma.innertube.pages.SearchSummaryPage
import re.muwmix.yuma.models.ItemsPage
import re.muwmix.yuma.network.NetworkMonitor
import re.muwmix.yuma.network.onNetworkReconnected
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultArgument
import re.muwmix.yuma.ui.screens.search.decodeOnlineSearchQuery
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject

enum class OnlineSearchSort {
    DEFAULT,
    VIEWS,
}

@HiltViewModel
class OnlineSearchViewModel
    @Inject
    constructor(
        @ApplicationContext val context: Context,
        savedStateHandle: SavedStateHandle,
        private val loadAiContentFilterPolicy: LoadAiContentFilterPolicyUseCase,
        private val filterAiContent: FilterAiContentUseCase,
        private val networkMonitor: NetworkMonitor,
    ) : ViewModel() {
        val query =
            decodeOnlineSearchQuery(
                savedStateHandle.get<String>(OnlineSearchResultArgument).orEmpty(),
            )
        val filter = MutableStateFlow<YouTube.SearchFilter?>(null)
        val sort = MutableStateFlow(OnlineSearchSort.DEFAULT)
        var summaryPage by mutableStateOf<SearchSummaryPage?>(null)
        val viewStateMap = mutableStateMapOf<String, ItemsPage?>()

        var isSummaryLoading by mutableStateOf(false)
            private set
        var summaryLoadFailed by mutableStateOf(false)
            private set
        val loadingFilterKeys = mutableStateMapOf<String, Boolean>()
        val filterLoadFailed = mutableStateMapOf<String, Boolean>()

        private val allModeFilters =
            listOf(
                FILTER_SONG,
                FILTER_VIDEO,
                FILTER_ALBUM,
                FILTER_ARTIST,
                FILTER_COMMUNITY_PLAYLIST,
                FILTER_FEATURED_PLAYLIST,
            )

        val isAllModeLoading: Boolean
            get() = isSummaryLoading || allModeFilters.any { loadingFilterKeys[it.value] == true }

        val hasAllModeError: Boolean
            get() = summaryLoadFailed || allModeFilters.any { filterLoadFailed[it.value] == true }

        fun isFilterLoading(filter: YouTube.SearchFilter): Boolean = loadingFilterKeys[filter.value] == true

        fun hasFilterError(filter: YouTube.SearchFilter): Boolean = filterLoadFailed[filter.value] == true

        init {
            viewModelScope.launch {
                filter.collect { selectedFilter ->
                    loadForFilter(selectedFilter)
                }
            }
            viewModelScope.launch {
                networkMonitor.isOnline.onNetworkReconnected().collect {
                    val selected = filter.value
                    val shouldRetry =
                        if (selected == null) {
                            summaryPage == null && (hasAllModeError || !isAllModeLoading)
                        } else {
                            viewStateMap[selected.value] == null && (hasFilterError(selected) || !isFilterLoading(selected))
                        }
                    if (shouldRetry) {
                        retry()
                    }
                }
            }
        }

        fun retry() {
            val selected = filter.value
            if (selected == null) {
                summaryLoadFailed = false
                allModeFilters.forEach { filterLoadFailed.remove(it.value) }
                loadForFilter(null)
            } else {
                filterLoadFailed.remove(selected.value)
                loadForFilter(selected)
            }
        }

        private fun loadForFilter(selectedFilter: YouTube.SearchFilter?) {
            if (selectedFilter == null) {
                viewModelScope.launch {
                    loadSummaryIfNeeded()
                }
                allModeFilters.forEach { allModeFilter ->
                    viewModelScope.launch {
                        loadFilterIfNeeded(allModeFilter)
                    }
                }
            } else {
                viewModelScope.launch {
                    loadFilterIfNeeded(selectedFilter)
                }
            }
        }

        private suspend fun readFilterPrefs(): Pair<Boolean, Boolean> =
            withContext(Dispatchers.IO) {
                val prefs = context.dataStore.data.first()
                (prefs[HideExplicitKey] ?: false) to (prefs[HideVideoKey] ?: false)
            }

        private suspend fun loadSummaryIfNeeded() {
            if (summaryPage != null || isSummaryLoading) return

            isSummaryLoading = true
            summaryLoadFailed = false
            try {
                YouTube
                    .searchSummary(query)
                    .onSuccess {
                        val aiContentFilterPolicy = loadAiContentFilterPolicy()
                        val (hideExplicit, hideVideo) = readFilterPrefs()
                        val contentFilteredPage =
                            it
                                .filterExplicit(hideExplicit)
                                .filterVideo(hideVideo)
                        summaryPage =
                            contentFilteredPage.copy(
                                summaries =
                                    contentFilteredPage.summaries.mapNotNull { summary ->
                                        val filteredItems = filterAiContent(summary.items, aiContentFilterPolicy)
                                        summary
                                            .copy(
                                                items =
                                                    if (summary.isTopResults) {
                                                        SearchRelevance.rank(query, filteredItems)
                                                    } else {
                                                        filteredItems
                                                    },
                                            )
                                            .takeIf { filteredSummary -> filteredSummary.items.isNotEmpty() }
                                    },
                            )
                    }.onFailure {
                        if (it is CancellationException) throw it
                        summaryLoadFailed = true
                        reportException(it)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                summaryLoadFailed = true
                reportException(e)
            } finally {
                isSummaryLoading = false
            }
        }

        private suspend fun loadFilterIfNeeded(filter: YouTube.SearchFilter) {
            val filterKey = filter.value
            if (viewStateMap.containsKey(filterKey) || loadingFilterKeys[filterKey] == true) return

            loadingFilterKeys[filterKey] = true
            filterLoadFailed[filterKey] = false
            try {
                YouTube
                    .search(query, filter)
                    .onSuccess { result ->
                        val aiContentFilterPolicy = loadAiContentFilterPolicy()
                        val (hideExplicit, hideVideo) = readFilterPrefs()
                        val filteredItems =
                            filterAiContent(
                                result.items
                                    .distinctBy { it.id }
                                    .filterExplicit(hideExplicit)
                                    .filterVideo(hideVideo),
                                aiContentFilterPolicy,
                            )
                        viewStateMap[filterKey] =
                            ItemsPage(
                                if (filter == FILTER_SONG || filter == FILTER_VIDEO) {
                                    SearchRelevance.rank(query, filteredItems)
                                } else {
                                    filteredItems
                                },
                                result.continuation,
                            )
                    }.onFailure {
                        if (it is CancellationException) throw it
                        filterLoadFailed[filterKey] = true
                        reportException(it)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                filterLoadFailed[filterKey] = true
                reportException(e)
            } finally {
                loadingFilterKeys.remove(filterKey)
            }
        }

        /** Filtros com uma continuação em andamento: a rolagem pede de novo antes da primeira responder. */
        private val loadingMoreKeys = mutableSetOf<String>()

        fun loadMore() {
            val filter = filter.value?.value ?: return
            if (!loadingMoreKeys.add(filter)) return
            viewModelScope.launch {
                try {
                    loadMoreFor(filter)
                } finally {
                    loadingMoreKeys.remove(filter)
                }
            }
        }

        private suspend fun loadMoreFor(filter: String) {
            run {
                val viewState = viewStateMap[filter] ?: return
                val continuation = viewState.continuation
                if (continuation != null) {
                    val searchResult =
                        YouTube.searchContinuation(continuation).getOrNull() ?: return
                    val aiContentFilterPolicy = loadAiContentFilterPolicy()
                    val (hideExplicit, hideVideo) = readFilterPrefs()
                    val continuedItems =
                        filterAiContent(
                            searchResult.items
                                .filterExplicit(hideExplicit)
                                .filterVideo(hideVideo),
                            aiContentFilterPolicy,
                        )
                    viewStateMap[filter] =
                        ItemsPage(
                            (viewState.items + continuedItems).distinctBy { it.id },
                            searchResult.continuation,
                        )
                }
            }
        }

        fun updateSort(sort: OnlineSearchSort) {
            this.sort.value = sort
        }

        fun sortedItems(
            items: List<YTItem>,
            sort: OnlineSearchSort = this.sort.value,
        ): List<YTItem> =
            when (sort) {
                OnlineSearchSort.DEFAULT -> {
                    items
                }

                OnlineSearchSort.VIEWS -> {
                    items
                        .withIndex()
                        .sortedWith(
                            compareByDescending<IndexedValue<YTItem>> {
                                (it.value as? SongItem)?.viewCount ?: Long.MIN_VALUE
                            }.thenBy { it.index },
                        ).map { it.value }
                }
            }
    }
