/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.search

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
import moe.rukamori.archivetune.aicontentfilter.FilterAiContentUseCase
import moe.rukamori.archivetune.aicontentfilter.LoadAiContentFilterPolicyUseCase
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.SearchFilter.Companion.FILTER_ALBUM
import moe.rukamori.archivetune.innertube.SearchFilter.Companion.FILTER_ARTIST
import moe.rukamori.archivetune.innertube.SearchFilter.Companion.FILTER_COMMUNITY_PLAYLIST
import moe.rukamori.archivetune.innertube.SearchFilter.Companion.FILTER_FEATURED_PLAYLIST
import moe.rukamori.archivetune.innertube.SearchFilter.Companion.FILTER_SONG
import moe.rukamori.archivetune.innertube.SearchFilter.Companion.FILTER_VIDEO
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.models.filterExplicit
import moe.rukamori.archivetune.innertube.models.filterVideo
import moe.rukamori.archivetune.innertube.pages.SearchSummaryPage
import moe.rukamori.archivetune.models.ItemsPage
import moe.rukamori.archivetune.network.NetworkMonitor
import moe.rukamori.archivetune.network.onNetworkReconnected
import moe.rukamori.archivetune.ui.screens.search.OnlineSearchResultArgument
import moe.rukamori.archivetune.ui.screens.search.decodeOnlineSearchQuery
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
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
                                        summary
                                            .copy(items = filterAiContent(summary.items, aiContentFilterPolicy))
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
                        viewStateMap[filterKey] =
                            ItemsPage(
                                filterAiContent(
                                    result.items
                                        .distinctBy { it.id }
                                        .filterExplicit(hideExplicit)
                                        .filterVideo(hideVideo),
                                    aiContentFilterPolicy,
                                ),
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

        fun loadMore() {
            val filter = filter.value?.value
            viewModelScope.launch {
                if (filter == null) return@launch
                val viewState = viewStateMap[filter] ?: return@launch
                val continuation = viewState.continuation
                if (continuation != null) {
                    val searchResult =
                        YouTube.searchContinuation(continuation).getOrNull() ?: return@launch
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
