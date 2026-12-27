/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.HideVideoKey
import re.muwmix.yuma.innertube.SearchFilter
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_ALBUM
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_ARTIST
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_COMMUNITY_PLAYLIST
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_FEATURED_PLAYLIST
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_SONG
import re.muwmix.yuma.innertube.SearchFilter.Companion.FILTER_VIDEO
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.models.filterVideo
import re.muwmix.yuma.network.NetworkMonitor
import re.muwmix.yuma.network.onNetworkReconnected
import re.muwmix.yuma.utils.dataStore

/** Onde procurar. "Tudo" junta um resumo de cada fonte. */
internal enum class SearchTab(
    @param:StringRes val labelRes: Int,
) {
    ALL(R.string.library_filter_everything),
    LIBRARY(R.string.filter_library),
    YOUTUBE(R.string.home_provider_youtube_music),
    SPOTIFY(R.string.spotify_integration),
}

internal enum class YouTubeSearchType(
    val filter: SearchFilter?,
    @param:StringRes val labelRes: Int,
) {
    TOP(null, R.string.search_type_top),
    SONGS(FILTER_SONG, R.string.filter_songs),
    VIDEOS(FILTER_VIDEO, R.string.filter_videos),
    ALBUMS(FILTER_ALBUM, R.string.filter_albums),
    ARTISTS(FILTER_ARTIST, R.string.filter_artists),
    COMMUNITY_PLAYLISTS(FILTER_COMMUNITY_PLAYLIST, R.string.filter_community_playlists),
    FEATURED_PLAYLISTS(FILTER_FEATURED_PLAYLIST, R.string.filter_featured_playlists),
    ;

    /** Só músicas e vídeos informam visualizações. */
    val canSortByViews: Boolean get() = this == TOP || this == SONGS || this == VIDEOS
}

internal enum class OnlineSearchSort(
    @param:StringRes val labelRes: Int,
) {
    DEFAULT(R.string.default_style),
    VIEWS(R.string.views),
}

/** Mais vistas primeiro. O que não informa visualizações vai para o fim, na ordem em que veio. */
internal fun List<YTItem>.sortedFor(sort: OnlineSearchSort): List<YTItem> =
    when (sort) {
        OnlineSearchSort.DEFAULT -> this
        OnlineSearchSort.VIEWS -> sortedByDescending { (it as? SongItem)?.viewCount ?: Long.MIN_VALUE }
    }

@HiltViewModel
internal class OnlineSearchViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val savedStateHandle: SavedStateHandle,
        networkMonitor: NetworkMonitor,
    ) : ViewModel() {
        val query = decodeOnlineSearchQuery(savedStateHandle.get<String>(OnlineSearchResultArgument).orEmpty())

        val tab: StateFlow<SearchTab> = savedStateHandle.getStateFlow(TAB_KEY, SearchTab.ALL)
        val type: StateFlow<YouTubeSearchType> = savedStateHandle.getStateFlow(TYPE_KEY, YouTubeSearchType.TOP)
        val sort: StateFlow<OnlineSearchSort> = savedStateHandle.getStateFlow(SORT_KEY, OnlineSearchSort.DEFAULT)

        private val pagers =
            YouTubeSearchType.entries.associateWith { type ->
                SearchPager(viewModelScope, YTItem::id) { next -> loadPage(type, next) }
            }

        init {
            results(YouTubeSearchType.TOP).start()
            // Voltando do sistema com outro tipo aberto, a lista dele também precisa carregar.
            results(type.value).start()
            viewModelScope.launch {
                networkMonitor.isOnline.onNetworkReconnected().collect { pagers.values.forEach { it.retryIfFailed() } }
            }
        }

        fun results(type: YouTubeSearchType): SearchPager<YTItem> = pagers.getValue(type)

        fun selectTab(tab: SearchTab) {
            savedStateHandle[TAB_KEY] = tab
        }

        fun selectType(type: YouTubeSearchType) {
            savedStateHandle[TYPE_KEY] = type
            results(type).start()
        }

        fun selectSort(sort: OnlineSearchSort) {
            savedStateHandle[SORT_KEY] = sort
        }

        // Sem a conta: os resultados personalizados pelo histórico tiravam a faixa buscada do primeiro lugar.
        private suspend fun loadPage(type: YouTubeSearchType, next: String?): SearchPage<YTItem> =
            withContext(Dispatchers.IO) {
                val page =
                    when {
                        next != null ->
                            YouTube.searchContinuation(next, useAccountContext = false).getOrThrow().let { SearchPage(it.items, it.continuation) }
                        type.filter == null ->
                            SearchPage(YouTube.searchSummary(query, useAccountContext = false).getOrThrow().summaries.flatMap { it.items })
                        else ->
                            YouTube.search(query, type.filter, useAccountContext = false).getOrThrow().let { SearchPage(it.items, it.continuation) }
                    }
                val prefs = context.dataStore.data.first()
                page.copy(
                    items =
                        page.items
                            .filterExplicit(prefs[HideExplicitKey] ?: false)
                            .filterVideo(prefs[HideVideoKey] ?: false),
                )
            }

        private companion object {
            const val TAB_KEY = "searchTab"
            const val TYPE_KEY = "searchType"
            const val SORT_KEY = "searchSort"
        }
    }
