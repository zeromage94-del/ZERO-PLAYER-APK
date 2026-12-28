/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.artist.ArtistItemsPrefetcher
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.extensions.filterBlockedArtists
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.BrowseEndpoint
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.pages.ArtistItemsPageLayout
import re.muwmix.yuma.models.ItemsPage
import re.muwmix.yuma.artist.completeArtistSongs
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.get
import re.muwmix.yuma.utils.reportException
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class ArtistItemsViewModel
    @Inject
    constructor(
        @ApplicationContext val context: Context,
        private val database: MusicDatabase,
        private val prefetcher: ArtistItemsPrefetcher,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val browseId = savedStateHandle.get<String>("browseId")!!
        val artistId = savedStateHandle.get<String>("artistId") ?: browseId
        private val params =
            savedStateHandle
                .get<String>("params")
                ?.takeUnless { it.isBlank() || it == "null" }

        // Nas grades o YouTube Music não manda o título: vale o nome da seção em que a pessoa tocou.
        private val sectionTitle = savedStateHandle.get<String>("title").orEmpty()

        val title = MutableStateFlow(sectionTitle)
        val itemsPage = MutableStateFlow<ItemsPage?>(null)
        val itemsLayout = MutableStateFlow(ArtistItemsPageLayout.LIST)

        val loadFailed = MutableStateFlow(false)

        init {
            retry()
        }

        fun retry() {
            Timber.tag("ArtistItemsTrace").d(
                "ViewModelLoadStart: browseId=$browseId, paramsPresent=${params != null}, paramsLength=${params?.length ?: 0}"
            )
            loadFailed.value = false
            viewModelScope.launch {
                val endpoint = BrowseEndpoint(browseId = browseId, params = params)
                (prefetcher.prefetched(endpoint)?.let { Result.success(it) } ?: YouTube.artistItems(endpoint))
                    .recoverCatching { error ->
                        if (error is CancellationException) throw error
                        delay(RETRY_DELAY_MS)
                        YouTube.artistItems(endpoint).getOrThrow()
                    }.onSuccess { artistItemsPage ->
                        title.value = sectionTitle.ifBlank { artistItemsPage.title }
                        itemsLayout.value = artistItemsPage.layout
                        val hideExplicit = withContext(Dispatchers.IO) { context.dataStore.data.first()[HideExplicitKey] ?: false }
                        val blockedArtistIds = database.getBlockedArtistIds().toSet()

                        val rawCount = artistItemsPage.items.size
                        val distinctItems = artistItemsPage.items.distinctBy { it.id }
                        val distinctCount = distinctItems.size
                        val explicitFilteredItems = distinctItems.filterExplicit(hideExplicit)
                        val explicitFilteredCount = explicitFilteredItems.size
                        val blockedFilteredItems = explicitFilteredItems.filterBlockedArtists(blockedArtistIds)
                        val blockedFilteredCount = blockedFilteredItems.size
                        val publishedCount = blockedFilteredItems.size

                        Timber.tag("ArtistItemsTrace").d(
                            "ViewModelLoadSuccess: browseId=%s, title=\"%s\", layout=%s, rawCount=%d, distinctCount=%d, explicitFilteredCount=%d, blockedFilteredCount=%d, publishedCount=%d, continuationPresent=%b",
                            browseId,
                            artistItemsPage.title,
                            artistItemsPage.layout,
                            rawCount,
                            distinctCount,
                            explicitFilteredCount,
                            blockedFilteredCount,
                            publishedCount,
                            artistItemsPage.continuation != null,
                        )

                        itemsPage.value =
                            ItemsPage(
                                items = blockedFilteredItems,
                                continuation = artistItemsPage.continuation,
                            )
                    }.onFailure {
                        Timber.tag("ArtistItemsTrace").e(
                            it,
                            "ViewModelLoadError: browseId=$browseId, message=${it.message}"
                        )
                        reportException(it)
                        loadFailed.value = true
                    }
            }
        }

        /** Todas as músicas da lista, inclusive as páginas que a tela ainda não mostrou. */
        suspend fun allSongs(): List<SongItem> {
            val page = itemsPage.value ?: return emptyList()
            val hideExplicit = withContext(Dispatchers.IO) { context.dataStore.data.first()[HideExplicitKey] ?: false }
            return completeArtistSongs(page.items, page.continuation, hideExplicit, database.getBlockedArtistIds().toSet()) {
                YouTube.artistItemsContinuation(it).getOrThrow()
            }
        }

        fun loadMore() {
            viewModelScope.launch {
                val oldItemsPage = itemsPage.value ?: return@launch
                val continuation = oldItemsPage.continuation ?: return@launch
                Timber.tag("ArtistItemsTrace").d(
                    "ViewModelLoadMoreStart: browseId=$browseId, continuationLen=${continuation.length}"
                )
                YouTube
                    .artistItemsContinuation(continuation)
                    .onSuccess { artistItemsContinuationPage ->
                        val hideExplicit = withContext(Dispatchers.IO) { context.dataStore.data.first()[HideExplicitKey] ?: false }
                        val blockedArtistIds = database.getBlockedArtistIds().toSet()

                        val prevPublishedCount = oldItemsPage.items.size
                        val rawContinuationCount = artistItemsContinuationPage.items.size
                        val combined = oldItemsPage.items + artistItemsContinuationPage.items
                        val distinctItems = combined.distinctBy { it.id }
                        val explicitFilteredItems = distinctItems.filterExplicit(hideExplicit)
                        val blockedFilteredItems = explicitFilteredItems.filterBlockedArtists(blockedArtistIds)
                        val publishedCount = blockedFilteredItems.size

                        Timber.tag("ArtistItemsTrace").d(
                            "ViewModelLoadMoreSuccess: browseId=%s, prevCount=%d, rawContinuationCount=%d, publishedCount=%d, continuationPresent=%b",
                            browseId,
                            prevPublishedCount,
                            rawContinuationCount,
                            publishedCount,
                            artistItemsContinuationPage.continuation != null,
                        )

                        itemsPage.update {
                            ItemsPage(
                                items = blockedFilteredItems,
                                continuation = artistItemsContinuationPage.continuation,
                            )
                        }
                    }.onFailure {
                        Timber.tag("ArtistItemsTrace").e(
                            it,
                            "ViewModelLoadMoreError: browseId=$browseId, message=${it.message}"
                        )
                        reportException(it)
                    }
            }
        }

        private companion object {
            const val RETRY_DELAY_MS = 1_000L
        }
    }
