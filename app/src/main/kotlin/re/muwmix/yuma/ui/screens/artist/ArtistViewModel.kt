/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.artist.ArtistBlockRequest
import re.muwmix.yuma.artist.ArtistItemsPrefetcher
import re.muwmix.yuma.artist.ObserveArtistBlockedUseCase
import re.muwmix.yuma.artist.SetArtistBlockedUseCase
import re.muwmix.yuma.artist.loadArtistSongs
import re.muwmix.yuma.artist.songsSection
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.extensions.filterBlockedArtists
import re.muwmix.yuma.extensions.filterExplicit
import re.muwmix.yuma.extensions.filterExplicitAlbums
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.pages.ArtistPage
import re.muwmix.yuma.utils.PageCache
import re.muwmix.yuma.utils.PageSource
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.get
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject
import re.muwmix.yuma.utils.youtubePageName

sealed interface ArtistBlockState {
    data object Loading : ArtistBlockState

    @Immutable
    data class Success(
        val isBlocked: Boolean,
    ) : ArtistBlockState

    data object Empty : ArtistBlockState

    @Immutable
    data class Error(
        @StringRes val messageRes: Int,
    ) : ArtistBlockState
}

sealed interface ArtistAction {
    data object Share : ArtistAction

    data object CopyLink : ArtistAction

    data object ToggleBlock : ArtistAction
}

sealed interface ArtistEvent {
    @Immutable
    data class Share(
        val link: String,
    ) : ArtistEvent

    @Immutable
    data class CopyLink(
        val link: String,
    ) : ArtistEvent

    @Immutable
    data class ShowMessage(
        @StringRes val messageRes: Int,
    ) : ArtistEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ArtistViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        observeArtistBlocked: ObserveArtistBlockedUseCase,
        private val setArtistBlocked: SetArtistBlockedUseCase,
        private val artistItemsPrefetcher: ArtistItemsPrefetcher,
        private val pageCache: PageCache,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        val artistId = savedStateHandle.get<String>("artistId")!!
        var artistPage by mutableStateOf<ArtistPage?>(null)

        var loadFailed by mutableStateOf(false)
            private set
        private val eventChannel = Channel<ArtistEvent>(capacity = Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()
        private var blockJob: Job? = null

        val libraryArtist =
            database
                .artist(artistId)
                .stateIn(viewModelScope, SharingStarted.Lazily, null)
        val blockState =
            observeArtistBlocked(artistId)
                .map { blocked ->
                    if (blocked == null) {
                        ArtistBlockState.Empty
                    } else {
                        ArtistBlockState.Success(isBlocked = blocked)
                    }
                }.catch {
                    emit(ArtistBlockState.Error(R.string.error_unknown))
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ArtistBlockState.Loading)
        val librarySongs =
            context.dataStore.data
                .map { it[HideExplicitKey] ?: false }
                .distinctUntilChanged()
                .flatMapLatest { hideExplicit ->
                    database.artistSongsByCreateDateAsc(artistId).map { it.filterExplicit(hideExplicit) } // show all
                    // database.artistSongsPreview(artistId).map { it.filterExplicit(hideExplicit) } // only preview
                }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
        val libraryAlbums =
            context.dataStore.data
                .map { it[HideExplicitKey] ?: false }
                .distinctUntilChanged()
                .flatMapLatest { hideExplicit ->
                    database.artistAlbumsPreview(artistId, previewSize = Int.MAX_VALUE).map { it.filterExplicitAlbums(hideExplicit) }
                }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

        init {
            // Load artist page and reload when hide explicit setting changes
            viewModelScope.launch {
                context.dataStore.data
                    .map { it[HideExplicitKey] ?: false }
                    .distinctUntilChanged()
                    .collect {
                        fetchArtistsFromYTM()
                    }
            }
        }

        fun fetchArtistsFromYTM() {
            viewModelScope.launch {
                val hideExplicit = withContext(Dispatchers.IO) { context.dataStore.data.first()[HideExplicitKey] ?: false }
                // O próprio artista fica de fora do filtro: bloqueado, a tela já esconde tudo, e ao desbloquear as
                // músicas voltam na hora.
                val blockedArtistIds = database.getBlockedArtistIds().toSet() - artistId
                loadFailed = false
                val pageName = youtubePageName("artist:$artistId")
                if (artistPage == null) {
                    artistPage =
                        pageCache
                            .load(PageSource.YOUTUBE, pageName, ArtistPage.serializer())
                            ?.visible(hideExplicit, blockedArtistIds)
                }
                YouTube
                    .artist(artistId)
                    .recoverCatching { error ->
                        if (error is CancellationException) throw error
                        delay(RETRY_DELAY_MS)
                        YouTube.artist(artistId).getOrThrow()
                    }.onSuccess { page ->
                        artistPage = page.visible(hideExplicit, blockedArtistIds)
                        pageCache.save(PageSource.YOUTUBE, pageName, ArtistPage.serializer(), page)
                        artistItemsPrefetcher.prefetchAlbums(page.sections)

                        withContext(Dispatchers.IO) {
                            database.artist(artistId).firstOrNull()?.artist?.let { artistEntity ->
                                database.update(artistEntity, page)
                            }
                        }
                    }.onFailure {
                        reportException(it)
                        if (artistPage == null) loadFailed = true
                    }
            }
        }

        private fun ArtistPage.visible(
            hideExplicit: Boolean,
            blockedArtistIds: Set<String>,
        ): ArtistPage =
            copy(
                sections =
                    sections.map { section ->
                        section.copy(
                            items =
                                section.items
                                    .filterExplicit(hideExplicit)
                                    .filterBlockedArtists(blockedArtistIds),
                        )
                    },
            )

        /** Músicas do "ver tudo" da primeira seção de músicas; sem ele, as que a página já mostra. */
        suspend fun allSongs(): List<SongItem> {
            val section = artistPage?.songsSection() ?: return emptyList()
            val endpoint = section.moreEndpoint ?: return section.items.filterIsInstance<SongItem>()
            val hideExplicit = withContext(Dispatchers.IO) { context.dataStore.data.first()[HideExplicitKey] ?: false }
            return loadArtistSongs(endpoint, hideExplicit, database.getBlockedArtistIds().toSet())
        }

        fun onAction(action: ArtistAction) {
            when (action) {
                ArtistAction.Share -> eventChannel.trySend(ArtistEvent.Share(artistShareLink()))
                ArtistAction.CopyLink -> eventChannel.trySend(ArtistEvent.CopyLink(artistShareLink()))
                ArtistAction.ToggleBlock -> toggleBlocked()
            }
        }

        private fun toggleBlocked() {
            if (blockJob?.isActive == true) return

            val pageArtist = artistPage?.artist
            val localArtist = libraryArtist.value?.artist
            val artistName = pageArtist?.title ?: localArtist?.name ?: return
            val currentlyBlocked = (blockState.value as? ArtistBlockState.Success)?.isBlocked == true

            blockJob =
                viewModelScope.launch {
                    try {
                        setArtistBlocked(
                            ArtistBlockRequest(
                                id = artistId,
                                name = artistName,
                                channelId = pageArtist?.channelId ?: localArtist?.channelId,
                                thumbnailUrl = pageArtist?.thumbnail ?: localArtist?.thumbnailUrl,
                                blocked = !currentlyBlocked,
                            ),
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (throwable: Throwable) {
                        reportException(throwable)
                        eventChannel.send(ArtistEvent.ShowMessage(R.string.error_unknown))
                    }
                }
        }

        private fun artistShareLink(): String = artistPage?.artist?.shareLink ?: "https://music.youtube.com/channel/$artistId"

        private companion object {
            const val RETRY_DELAY_MS = 1_000L
        }
    }
