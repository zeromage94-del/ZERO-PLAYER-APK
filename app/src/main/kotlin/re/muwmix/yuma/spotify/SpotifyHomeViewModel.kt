package re.muwmix.yuma.spotify

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.models.SpotifyRecentItem
import re.muwmix.yuma.network.NetworkMonitor
import re.muwmix.yuma.network.onNetworkReconnected
import re.muwmix.yuma.spotify.library.isSpotifySessionRejected
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyHomeFeed
import re.muwmix.yuma.spotify.models.SpotifyHomeFeedItem
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyRecentlyPlayed
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.reportException
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class SpotifyHomeViewModel @Inject constructor(
    private val repository: SpotifyLibraryRepository,
    private val profileCache: SpotifyProfileCache,
    private val networkMonitor: NetworkMonitor,
    private val fromListening: SpotifyFromListening,
) : ViewModel() {

    private val _screenState = MutableStateFlow<SpotifyHomeScreenState>(SpotifyHomeScreenState.Loading)
    val screenState: StateFlow<SpotifyHomeScreenState> = _screenState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private var loadJob: Job? = null
    @Volatile
    private var showingCachedOnly: Boolean = false

    private val _navigationEvents = MutableSharedFlow<SpotifyHomeNavigationEvent>(extraBufferCapacity = 1)
    val navigationEvents: SharedFlow<SpotifyHomeNavigationEvent> = _navigationEvents.asSharedFlow()

    init {
        load()
        viewModelScope.launch {
            networkMonitor.isOnline.onNetworkReconnected().collect {
                val current = _screenState.value
                val isRecoverableError = current is SpotifyHomeScreenState.Error && !current.notAuthenticated
                if (isRecoverableError || current is SpotifyHomeScreenState.Empty || current is SpotifyHomeScreenState.Loading || showingCachedOnly) {
                    load(force = true)
                }
            }
        }
    }

    fun onAction(action: SpotifyHomeAction) {
        when (action) {
            SpotifyHomeAction.Refresh -> load(force = true)
            is SpotifyHomeAction.ArtistClick -> resolveArtist(action.artist)
        }
    }

    private fun resolveArtist(artist: SpotifyArtist) {
        viewModelScope.launch(Dispatchers.IO) {
            val searchResult = YouTube.search(artist.name, YouTube.SearchFilter.FILTER_ARTIST)
            searchResult.onFailure { error ->
                Timber.tag("SpotifyHomeViewModel").w(error, "Failed to search artist '%s' on YouTube", artist.name)
            }
            val artistItems = searchResult.getOrNull()?.items?.filterIsInstance<ArtistItem>().orEmpty()
            val artistItem = artistItems.firstOrNull { SpotifyPageTargets.sameArtist(it.title, artist.name) }
                ?: artistItems.firstOrNull()
            if (artistItem != null) {
                _navigationEvents.emit(SpotifyHomeNavigationEvent.OpenArtist(artistItem.id))
            } else {
                Timber.tag("SpotifyHomeViewModel").w("No matching YouTube artist found for '%s'", artist.name)
            }
        }
    }

    private fun load(force: Boolean = false) {
        if (!force && loadJob?.isActive == true) return
        loadJob?.cancel()
        // Dados de rede recentes (mesmo de outra instância do ViewModel): não repete as 5 chamadas.
        val fresh = lastNetworkSuccess
        if (!force &&
            fresh != null &&
            fresh.tokenHash == SpotifyGraphqlClient.accessToken?.hashCode() &&
            System.currentTimeMillis() - fresh.loadedAtMs < NetworkCacheTtlMs
        ) {
            _screenState.value = fresh.state
            return
        }
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val currentJob = coroutineContext[Job]
            if (force) {
                _isRefreshing.value = true
            }

            val cachedData = profileCache.restore()
            val hasCachedData =
                cachedData.recentItems.isNotEmpty() ||
                    cachedData.topTracks.isNotEmpty() ||
                    cachedData.frequentArtists.isNotEmpty() ||
                    cachedData.sections.isNotEmpty()

            if (hasCachedData) {
                if (_screenState.value !is SpotifyHomeScreenState.Success) {
                    val cachedSections =
                        if (cachedData.sections.isNotEmpty()) {
                            cachedData.sections
                        } else if (cachedData.topTracks.isNotEmpty()) {
                            listOf(
                                SpotifyHomeSection(
                                    title = "spotify_top_tracks",
                                    type = SectionType.TRACKS,
                                    tracks = cachedData.topTracks,
                                ),
                            )
                        } else {
                            emptyList()
                        }
                    showingCachedOnly = true
                    _screenState.value =
                        SpotifyHomeScreenState.Success(
                            sections = SpotifyFromListening.place(cachedSections, fromListening.saved()),
                            recentItems = cachedData.recentItems,
                            frequentArtists = cachedData.frequentArtists,
                        )
                }
            } else if (_screenState.value !is SpotifyHomeScreenState.Success) {
                _screenState.update { SpotifyHomeScreenState.Loading }
            }

            try {
                val session = repository.restoreSession()
                if (session.isExpired) {
                    onSessionExpired()
                    return@launch
                }
                if (!force && hasCachedData && System.currentTimeMillis() - cachedData.timestamp in 0 until SavedPageTtlMs) {
                    showingCachedOnly = false
                    addListeningRows()
                    return@launch
                }
                // Sem rede: a sessão pode ser válida, então ela fica e a tela oferece tentar de novo.
                if (!session.isAuthenticated) throw IOException("Spotify could not be reached")

                val sections = mutableListOf<SpotifyHomeSection>()
                var frequentArtists = emptyList<SpotifyArtist>()
                var recentItems = emptyList<SpotifyRecentItem>()

                val feed = repository.withTokenRetry { fetchFeed() }
                val recentlyPlayedResult = feed.recentlyPlayed
                val topTracksResult = feed.topTracks
                val newReleasesResult = feed.newReleases
                val homeResult = feed.home
                val topArtistsResult = feed.topArtists

                recentlyPlayedResult.onSuccess { recentlyPlayed ->
                    val recentTracks = recentlyPlayed.items.map { it.track }.filter { it.name.isNotBlank() }
                    if (recentTracks.isNotEmpty()) {
                        sections.add(
                            SpotifyHomeSection(
                                title = "spotify_recently_played_tracks",
                                type = SectionType.TRACKS,
                                tracks = recentTracks,
                            )
                        )
                    }
                }

                var topTracksList = emptyList<SpotifyTrack>()
                topTracksResult.onSuccess { topTracks ->
                    if (topTracks.items.isNotEmpty()) {
                        topTracksList = topTracks.items
                        sections.add(
                            SpotifyHomeSection(
                                title = "spotify_top_tracks",
                                type = SectionType.TRACKS,
                                tracks = topTracks.items
                            )
                        )
                    }
                }

                if (topTracksList.isEmpty() && cachedData.topTracks.isNotEmpty()) {
                    sections.add(
                        SpotifyHomeSection(
                            title = "spotify_top_tracks",
                            type = SectionType.TRACKS,
                            tracks = cachedData.topTracks
                        )
                    )
                }

                newReleasesResult.onSuccess { newReleases ->
                    val albums = newReleases.albums?.items.orEmpty()
                    if (albums.isNotEmpty()) {
                        sections.add(
                            SpotifyHomeSection(
                                title = "spotify_new_releases",
                                type = SectionType.ALBUMS,
                                albums = albums
                            )
                        )
                    }
                }

                topArtistsResult.onSuccess { topArtists ->
                    frequentArtists = topArtists.items
                }
                if (frequentArtists.isEmpty()) {
                    frequentArtists = cachedData.frequentArtists
                }

                homeResult.onSuccess { feed ->
                    feed.sections.forEach { raw ->
                        val isRecent = raw.isShortsOrRecent

                        if (isRecent && recentItems.isEmpty()) {
                            recentItems = raw.items.mapNotNull { item ->
                                when (item) {
                                    is SpotifyHomeFeedItem.Album -> SpotifyRecentItem.Album(
                                        id = item.id,
                                        title = item.name,
                                        subtitle = item.artists.joinToString { it.name },
                                        thumbnailUrl = item.imageUrl,
                                        artists = item.artists
                                    )
                                    is SpotifyHomeFeedItem.Playlist -> SpotifyRecentItem.Playlist(
                                        id = item.id,
                                        title = item.name,
                                        subtitle = item.ownerName.orEmpty(),
                                        thumbnailUrl = item.imageUrl,
                                        trackCount = item.totalCount
                                    )
                                    is SpotifyHomeFeedItem.Artist -> null
                                }
                            }
                        } else if (!isRecent) {
                            val converted = convertHomeSection(raw)
                            if (converted != null) {
                                sections.add(converted)
                            }
                        }
                    }
                }

                if (recentItems.isEmpty()) {
                    recentItems = cachedData.recentItems
                }
                if (sections.isEmpty() && cachedData.sections.isNotEmpty()) {
                    sections.addAll(cachedData.sections)
                }

                val allNetworkCallsFailed = feed.all.none { it.isSuccess }

                if (!allNetworkCallsFailed && (recentItems.isNotEmpty() || topTracksList.isNotEmpty() || frequentArtists.isNotEmpty() || sections.isNotEmpty())) {
                    profileCache.persist(
                        SpotifyProfileCachedData(
                            recentItems = recentItems,
                            topTracks = topTracksList.ifEmpty { cachedData.topTracks },
                            frequentArtists = frequentArtists,
                            sections = sections.toList(),
                            // Sem o feed principal a página está incompleta: serve para abrir, mas é buscada de novo.
                            timestamp = if (homeResult.isSuccess) System.currentTimeMillis() else 0L,
                        ),
                    )
                }

                if (sections.isEmpty() && recentItems.isEmpty() && frequentArtists.isEmpty()) {
                    if (allNetworkCallsFailed) {
                        _screenState.update { SpotifyHomeScreenState.Error(R.string.error_unknown) }
                    } else {
                        showingCachedOnly = false
                        _screenState.update { SpotifyHomeScreenState.Empty }
                    }
                } else {
                    val shown = (_screenState.value as? SpotifyHomeScreenState.Success)?.sections.orEmpty()
                    val success =
                        SpotifyHomeScreenState.Success(
                            sections =
                                SpotifyFromListening.place(
                                    if (force) sections else keepShownOrder(shown, sections),
                                    fromListening.saved(),
                                ),
                            recentItems = recentItems,
                            frequentArtists = frequentArtists,
                        )
                    _screenState.update { success }
                    if (!allNetworkCallsFailed) {
                        showingCachedOnly = false
                        lastNetworkSuccess =
                            NetworkSnapshot(
                                loadedAtMs = System.currentTimeMillis(),
                                tokenHash = SpotifyGraphqlClient.accessToken?.hashCode(),
                                state = success,
                            )
                    }
                }
                if (!allNetworkCallsFailed) addListeningRows()

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.isSpotifySessionRejected()) {
                    onSessionExpired()
                } else if (_screenState.value !is SpotifyHomeScreenState.Success) {
                    _screenState.update { SpotifyHomeScreenState.Error(R.string.error_unknown) }
                }
            } finally {
                if (loadJob === currentJob) {
                    _isRefreshing.value = false
                }
            }
        }
    }

    /** Uma vez por dia, depois de a tela já estar pronta: estas linhas não atrasam as outras. */
    private suspend fun addListeningRows() {
        val rows = fromListening.refresh() ?: return
        val current = _screenState.value as? SpotifyHomeScreenState.Success ?: return
        val updated = current.copy(sections = SpotifyFromListening.place(current.sections, rows))
        _screenState.value = updated
        lastNetworkSuccess = lastNetworkSuccess?.let { NetworkSnapshot(it.loadedAtMs, it.tokenHash, updated) }
    }

    /** Esquece a sessão recusada e volta para a tela inicial padrão, que substitui esta na hora. */
    private suspend fun onSessionExpired() {
        lastNetworkSuccess = null
        _screenState.value = SpotifyHomeScreenState.Error(R.string.spotify_not_connected, notAuthenticated = true)
        try {
            repository.expireSession()
        } catch (e: IOException) {
            reportException(e)
        }
    }

    /** Lança o erro 401 quando o Spotify recusou todas as chamadas; uma recusa isolada não encerra a sessão. */
    private suspend fun fetchFeed(): SpotifyHomeFeedResults =
        coroutineScope {
            // No máximo 2 chamadas simultâneas: rajadas de 5 disparavam 429 no Spotify.
            val permits = Semaphore(2)
            val recentlyPlayed = async { permits.withPermit { Spotify.recentlyPlayed(limit = 20) } }
            val topTracks = async { permits.withPermit { Spotify.topTracks(limit = 20) } }
            val newReleases = async { permits.withPermit { Spotify.newReleases(limit = 20) } }
            val home = async { permits.withPermit { Spotify.home(sectionItemsLimit = 10) } }
            val topArtists = async { permits.withPermit { Spotify.topArtists(limit = 20) } }
            val results =
                SpotifyHomeFeedResults(
                    recentlyPlayed = recentlyPlayed.await(),
                    topTracks = topTracks.await(),
                    newReleases = newReleases.await(),
                    home = home.await(),
                    topArtists = topArtists.await(),
                )
            if (results.all.none { it.isSuccess }) {
                results.all.firstNotNullOfOrNull { result -> result.exceptionOrNull()?.takeIf { it.isSpotifySessionRejected() } }
                    ?.let { throw it }
            }
            results
        }

    private class SpotifyHomeFeedResults(
        val recentlyPlayed: Result<SpotifyRecentlyPlayed>,
        val topTracks: Result<SpotifyPaging<SpotifyTrack>>,
        val newReleases: Result<NewReleasesResponse>,
        val home: Result<SpotifyHomeFeed>,
        val topArtists: Result<SpotifyPaging<SpotifyArtist>>,
    ) {
        val all: List<Result<*>> get() = listOf(recentlyPlayed, topTracks, newReleases, home, topArtists)
    }

    private class NetworkSnapshot(
        val loadedAtMs: Long,
        val tokenHash: Int?,
        val state: SpotifyHomeScreenState.Success,
    )

    private companion object {
        const val NetworkCacheTtlMs = 5 * 60_000L

        /** O Início salvo há menos que isto vale como o de agora; puxar para atualizar sempre busca de novo. */
        const val SavedPageTtlMs = 15 * 60_000L

        @Volatile
        var lastNetworkSuccess: NetworkSnapshot? = null
    }
}
