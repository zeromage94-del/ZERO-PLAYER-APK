/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyPlaylistPaging
import re.muwmix.yuma.spotify.isSpotifyListComplete
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTrack
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTracksRef
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SpotifyPlaylistsRepository
    @Inject
    constructor(
        private val sessionRepository: SpotifySessionRepository,
        private val cacheStore: SpotifyCacheStore,
    ) {
        private val _playlists = MutableStateFlow<List<SpotifyPlaylist>>(emptyList())
        val playlists: StateFlow<List<SpotifyPlaylist>> = _playlists.asStateFlow()

        private val _isRefreshing = MutableStateFlow(false)
        val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

        private val _errorMessage = MutableStateFlow<String?>(null)
        val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

        suspend fun restoreCachedPlaylists() {
            withContext(Dispatchers.IO) {
                if (_playlists.value.isNotEmpty()) return@withContext
                val cached = cacheStore.loadPlaylists()
                if (cached.isNotEmpty()) {
                    _playlists.value = cached
                }
            }
        }

        suspend fun refreshPlaylists(): List<SpotifyPlaylist> = refreshPlaylistListing().playlists

        /** Como [refreshPlaylists], dizendo também se a lista veio inteira. Em falha, a última lista conhecida. */
        suspend fun refreshPlaylistListing(): SpotifyPlaylistListing =
            withContext(Dispatchers.IO) {
                _isRefreshing.value = true
                _errorMessage.value = null
                try {
                    sessionRepository.ensureAuthenticated()
                    val loaded = fetchAllPlaylists()
                    _playlists.value = loaded.playlists
                    cacheStore.savePlaylists(loaded.playlists)
                    loaded
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    reportException(error)
                    _errorMessage.value = error.message ?: error.toString()
                    SpotifyPlaylistListing(_playlists.value, isComplete = false)
                } finally {
                    _isRefreshing.value = false
                }
            }

        suspend fun playlist(playlistId: String): SpotifyPlaylist =
            withContext(Dispatchers.IO) {
                sessionRepository.ensureAuthenticated()
                sessionRepository.spotifyCallWithTokenRetry {
                    Spotify.playlist(playlistId).getOrThrow()
                }
            }

        suspend fun playlistTracks(playlistId: String): List<SpotifyTrack> =
            withContext(Dispatchers.IO) {
                sessionRepository.ensureAuthenticated()

                suspend fun page(
                    offset: Int,
                    limit: Int,
                ) = sessionRepository.spotifyCallWithTokenRetry {
                    Spotify
                        .playlistTracks(
                            playlistId = playlistId,
                            limit = limit,
                            offset = offset,
                        ).getOrThrow()
                }

                val items =
                    (1..PARALLEL_READ_ATTEMPTS).firstNotNullOfOrNull { readInParallel(::page) }
                        ?: readInSequence(::page)
                items.mapNotNull { it.track?.takeUnless(SpotifyTrack::isLocal) }
            }

        private suspend fun readInParallel(
            page: suspend (offset: Int, limit: Int) -> SpotifyPaging<SpotifyPlaylistTrack>,
        ): List<SpotifyPlaylistTrack>? {
            val first = page(0, TRACK_PAGE_SIZE)
            val total = first.total
            val firstCount = first.rawItemCount ?: first.items.size
            if (firstCount == 0 || firstCount >= total) return first.items.takeIf { firstCount == total }

            val pageSize = first.rawItemCount ?: first.items.size
            val permits = Semaphore(TRACK_PAGE_PARALLELISM)
            val laterPages =
                coroutineScope {
                    (pageSize until total step pageSize)
                        .map { offset -> async { offset to permits.withPermit { page(offset, pageSize) } } }
                        .awaitAll()
                }

            val items = ArrayList<SpotifyPlaylistTrack>(total)
            items += first.items
            for ((offset, later) in laterPages) {
                if (later.total != total || (later.rawItemCount ?: later.items.size) != minOf(pageSize, total - offset)) return null
                items += later.items
            }
            return items
        }

        private suspend fun readInSequence(
            page: suspend (offset: Int, limit: Int) -> SpotifyPaging<SpotifyPlaylistTrack>,
        ): List<SpotifyPlaylistTrack> {
            return SpotifyPlaylistPaging.readAll(pageSize = SEQUENTIAL_PAGE_SIZE, retryDelayMs = 0L, page = page)
        }

        suspend fun playlistsWithoutCounts(): List<SpotifyPlaylist> =
            withContext(Dispatchers.IO) {
                sessionRepository.ensureAuthenticated()
                fetchAllPlaylists(fillMissingCounts = false).playlists
            }

        internal suspend fun fetchAllPlaylists(fillMissingCounts: Boolean = true): SpotifyPlaylistListing {
            val playlists = ArrayList<SpotifyPlaylist>()
            var offset = 0
            var total = 0
            val limit = 50

            while (true) {
                val page =
                    sessionRepository.spotifyCallWithTokenRetry {
                        Spotify.myPlaylists(limit = limit, offset = offset).getOrThrow()
                    }
                total = page.total
                // Página só com itens ilegíveis não é o fim da lista; página bruta vazia é.
                val advanced = page.rawItemCount ?: page.items.size
                if (advanced <= 0) break
                playlists +=
                    page.items.map { playlist ->
                        if (!fillMissingCounts || playlist.tracks?.total != null) {
                            playlist
                        } else {
                            playlistTrackCount(playlist.id)
                                ?.let { playlist.copy(tracks = SpotifyPlaylistTracksRef(total = it)) }
                                ?: playlist
                        }
                    }
                offset += advanced
                if (offset >= total) break
            }

            return SpotifyPlaylistListing(playlists, isComplete = isSpotifyListComplete(offset, total))
        }

        internal suspend fun playlistTrackCount(playlistId: String): Int? =
            try {
                sessionRepository.spotifyCallWithTokenRetry {
                    Spotify
                        .playlistTracks(
                            playlistId = playlistId,
                            limit = 1,
                            offset = 0,
                        ).getOrThrow()
                }.total
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                reportException(error)
                null
            }

        internal fun clear() {
            _playlists.value = emptyList()
            _errorMessage.value = null
        }

        private companion object {
            const val TRACK_PAGE_SIZE = 500
            const val TRACK_PAGE_PARALLELISM = 6
            const val PARALLEL_READ_ATTEMPTS = 2
            const val SEQUENTIAL_PAGE_SIZE = 100
        }
    }

/** Playlists lidas do Spotify. Só com [isComplete] a ausência de uma playlist significa que ela saiu de lá. */
data class SpotifyPlaylistListing(
    val playlists: List<SpotifyPlaylist>,
    val isComplete: Boolean,
)
