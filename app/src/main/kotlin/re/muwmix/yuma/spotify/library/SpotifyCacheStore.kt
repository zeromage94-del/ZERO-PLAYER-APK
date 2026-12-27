/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.library

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.builtins.ListSerializer
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.PageCache
import re.muwmix.yuma.utils.PageSource
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SpotifyCacheStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val pages by lazy { PageCache(context.cacheDir) }

        suspend fun loadPlaylists(): List<SpotifyPlaylist> =
            pages.load(PageSource.SPOTIFY, PLAYLISTS, ListSerializer(SpotifyPlaylist.serializer())).orEmpty()

        suspend fun savePlaylists(playlists: List<SpotifyPlaylist>) =
            pages.save(PageSource.SPOTIFY, PLAYLISTS, ListSerializer(SpotifyPlaylist.serializer()), playlists)

        suspend fun loadLikedSongs(): List<SpotifyTrack> =
            pages.load(PageSource.SPOTIFY, LIKED_SONGS, ListSerializer(SpotifyTrack.serializer())).orEmpty()

        suspend fun saveLikedSongs(tracks: List<SpotifyTrack>) =
            pages.save(PageSource.SPOTIFY, LIKED_SONGS, ListSerializer(SpotifyTrack.serializer()), tracks)

        suspend fun clearPlaylistsCache() = savePlaylists(emptyList())

        suspend fun clearLikedSongsCache() = saveLikedSongs(emptyList())

        internal companion object {
            const val PLAYLISTS = "library-playlists"
            const val LIKED_SONGS = "liked-songs"
        }
    }
