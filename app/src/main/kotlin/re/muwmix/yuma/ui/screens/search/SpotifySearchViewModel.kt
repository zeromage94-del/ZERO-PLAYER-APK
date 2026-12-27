/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.network.NetworkMonitor
import re.muwmix.yuma.network.onNetworkReconnected
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyLibraryRepository
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifySearchResult
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.sync.SpotifyTokenManager
import re.muwmix.yuma.utils.dataStore

private const val SPOTIFY_PAGE_SIZE = 20

/** Um resultado do Spotify, de qualquer tipo. */
@Immutable
internal sealed interface SpotifyFound {
    val key: String

    data class Track(val track: SpotifyTrack) : SpotifyFound {
        override val key get() = "track:${track.id}"
    }

    data class Album(val album: SpotifyAlbum) : SpotifyFound {
        override val key get() = "album:${album.id}"
    }

    data class Artist(val artist: SpotifyArtist) : SpotifyFound {
        override val key get() = "artist:${artist.id}"
    }

    data class Playlist(val playlist: SpotifyPlaylist) : SpotifyFound {
        override val key get() = "playlist:${playlist.id}"
    }
}

internal enum class SpotifySearchType(
    @param:StringRes val labelRes: Int,
) {
    TRACKS(R.string.filter_songs),
    ALBUMS(R.string.filter_albums),
    ARTISTS(R.string.filter_artists),
    PLAYLISTS(R.string.filter_playlists),
}

/** Uma leva de um tipo. O Spotify responde todos os tipos juntos, com a mesma posição. */
internal fun SpotifySearchResult.pageOf(
    type: SpotifySearchType,
    offset: Int,
    limit: Int,
): SearchPage<SpotifyFound> {
    val (items, total) =
        when (type) {
            SpotifySearchType.TRACKS -> tracks?.items.orEmpty().map(SpotifyFound::Track) to tracks?.total
            SpotifySearchType.ALBUMS -> albums?.items.orEmpty().map(SpotifyFound::Album) to albums?.total
            SpotifySearchType.ARTISTS -> artists?.items.orEmpty().map(SpotifyFound::Artist) to artists?.total
            SpotifySearchType.PLAYLISTS -> playlists?.items.orEmpty().map(SpotifyFound::Playlist) to playlists?.total
        }
    val next = (offset + limit).takeIf { it < (total ?: 0) }
    return SearchPage(items, next?.toString())
}

/** O resumo da aba "Tudo": três músicas, um álbum e uma playlist. O que faltar é completado com mais músicas. */
internal fun SpotifySearchResult.overview(limit: Int): List<SpotifyFound> {
    val songs = tracks?.items.orEmpty().map(SpotifyFound::Track)
    val others =
        listOfNotNull(
            albums?.items?.firstOrNull()?.let(SpotifyFound::Album),
            playlists?.items?.firstOrNull()?.let(SpotifyFound::Playlist),
        )
    return songs.take(limit - others.size) + others
}

@HiltViewModel
internal class SpotifySearchViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val savedStateHandle: SavedStateHandle,
        private val repository: SpotifyLibraryRepository,
        networkMonitor: NetworkMonitor,
    ) : ViewModel() {
        private val query = decodeOnlineSearchQuery(savedStateHandle.get<String>(OnlineSearchResultArgument).orEmpty())

        val type: StateFlow<SpotifySearchType> = savedStateHandle.getStateFlow(TYPE_KEY, SpotifySearchType.TRACKS)

        /** A primeira resposta já traz todos os tipos: trocar de tipo não busca de novo. */
        private var firstResult: SpotifySearchResult? = null

        val overview =
            SearchPager(viewModelScope, SpotifyFound::key) { SearchPage(firstPage().overview(SPOTIFY_OVERVIEW_SIZE)) }

        private val pagers =
            SpotifySearchType.entries.associateWith { type ->
                SearchPager(viewModelScope, SpotifyFound::key) { next ->
                    val offset = next?.toInt() ?: 0
                    (if (next == null) firstPage() else fetch(offset)).pageOf(type, offset, SPOTIFY_PAGE_SIZE)
                }
            }

        init {
            viewModelScope.launch {
                networkMonitor.isOnline.onNetworkReconnected().collect {
                    overview.retryIfFailed()
                    pagers.values.forEach { it.retryIfFailed() }
                }
            }
        }

        fun results(type: SpotifySearchType): SearchPager<SpotifyFound> = pagers.getValue(type)

        fun selectType(type: SpotifySearchType) {
            savedStateHandle[TYPE_KEY] = type
        }

        private suspend fun firstPage(): SpotifySearchResult = firstResult ?: fetch(offset = 0).also { firstResult = it }

        private suspend fun fetch(offset: Int): SpotifySearchResult =
            withContext(Dispatchers.IO) {
                val hideExplicit = context.dataStore.data.first()[HideExplicitKey] ?: false
                SpotifyTokenManager.ensureToken(context)
                val result = repository.withTokenRetry { Spotify.search(query, limit = SPOTIFY_PAGE_SIZE, offset = offset).getOrThrow() }
                if (!hideExplicit) return@withContext result
                result.copy(tracks = result.tracks?.let { page -> page.copy(items = page.items.filterNot { it.explicit }) })
            }

        private companion object {
            const val TYPE_KEY = "spotifySearchType"
        }
    }
