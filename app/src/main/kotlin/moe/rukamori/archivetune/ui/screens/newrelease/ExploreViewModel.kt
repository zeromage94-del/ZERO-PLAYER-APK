/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.newrelease

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.extensions.filterBlockedArtists
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.filterExplicit
import moe.rukamori.archivetune.innertube.models.filterVideo
import moe.rukamori.archivetune.innertube.pages.ExplorePage
import moe.rukamori.archivetune.network.NetworkMonitor
import moe.rukamori.archivetune.network.onNetworkReconnected
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

sealed interface ExploreScreenState {
    data object Loading : ExploreScreenState
    data class Success(val page: ExplorePage) : ExploreScreenState
    data class Error(val messageResId: Int) : ExploreScreenState
}

@HiltViewModel
class ExploreViewModel
    @Inject
    constructor(
        @ApplicationContext val context: Context,
        val database: MusicDatabase,
        private val networkMonitor: NetworkMonitor,
    ) : ViewModel() {
        val explorePage = MutableStateFlow<ExplorePage?>(null)

        private val _screenState = MutableStateFlow<ExploreScreenState>(ExploreScreenState.Loading)
        val screenState: StateFlow<ExploreScreenState> = _screenState.asStateFlow()

        private var loadJob: Job? = null

        fun retry() {
            startLoad(force = true)
        }

        private fun startLoad(force: Boolean = false) {
            if (!force && loadJob?.isActive == true) return
            loadJob?.cancel()
            if (explorePage.value == null) {
                _screenState.value = ExploreScreenState.Loading
            }
            loadJob = viewModelScope.launch(Dispatchers.IO) {
                load()
            }
        }

        private suspend fun load() {
            try {
                YouTube
                    .explore()
                    .onSuccess { page ->
                        val prefs = context.dataStore.data.first()
                        val hideExplicit = prefs[HideExplicitKey] ?: false
                        val hideVideo = prefs[HideVideoKey] ?: false
                        val blockedArtistIds = database.getBlockedArtistIds().toSet()
                        val artists: MutableMap<Int, String> = mutableMapOf()
                        val favouriteArtists: MutableMap<Int, String> = mutableMapOf()
                        database.allArtistsByPlayTime().first().let { list ->
                            var favIndex = 0
                            for ((artistsIndex, artist) in list.withIndex()) {
                                artists[artistsIndex] = artist.id
                                if (artist.artist.bookmarkedAt != null) {
                                    favouriteArtists[favIndex] = artist.id
                                    favIndex++
                                }
                            }
                        }
                        val filteredPage =
                            page.copy(
                                newReleaseAlbums =
                                    page.newReleaseAlbums
                                        .sortedBy { album ->
                                            val artistIds = album.artists.orEmpty().mapNotNull { it.id }
                                            val firstArtistKey =
                                                artistIds.firstNotNullOfOrNull { artistId ->
                                                    if (artistId in favouriteArtists.values) {
                                                        favouriteArtists.entries.firstOrNull { it.value == artistId }?.key
                                                    } else {
                                                        artists.entries.firstOrNull { it.value == artistId }?.key
                                                    }
                                                } ?: Int.MAX_VALUE
                                            firstArtistKey
                                        }.filterExplicit(hideExplicit)
                                        .filterVideo(hideVideo)
                                        .filterBlockedArtists(blockedArtistIds),
                            )
                        explorePage.value = filteredPage
                        _screenState.value = ExploreScreenState.Success(filteredPage)
                    }.onFailure {
                        if (it is CancellationException) throw it
                        reportException(it)
                        if (explorePage.value == null) {
                            _screenState.value = ExploreScreenState.Error(R.string.error_unknown)
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
                if (explorePage.value == null) {
                    _screenState.value = ExploreScreenState.Error(R.string.error_unknown)
                }
            }
        }

        init {
            startLoad()
            viewModelScope.launch {
                networkMonitor.isOnline.onNetworkReconnected().collect {
                    if (explorePage.value == null || _screenState.value is ExploreScreenState.Error || _screenState.value is ExploreScreenState.Loading) {
                        retry()
                    }
                }
            }
        }
    }
