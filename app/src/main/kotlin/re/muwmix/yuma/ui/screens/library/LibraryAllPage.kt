/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideYtmLikedSongsKey
import re.muwmix.yuma.constants.LibraryGridViewKey
import re.muwmix.yuma.constants.LibraryOrderKey
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.spotify.SpotifyLibraryViewModel
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/** Com busca, "Tudo" também acha músicas; passa disso a página "Músicas" mostra o resto. */
private const val SEARCH_SONG_LIMIT = 50

/** Aba "Tudo": quatro atalhos e uma lista só com playlists, álbuns e artistas. */
@Composable
internal fun LibraryAllPage(
    navController: NavController,
    query: String,
    scrollSignal: Int,
    viewModel: LibraryMixViewModel = hiltViewModel(),
    spotifyViewModel: SpotifyLibraryViewModel = hiltViewModel(),
) {
    val database = LocalDatabase.current
    val isSpotifyActive = rememberIsSpotifyActive()
    val actions = rememberLibraryActions(navController)
    val nowPlaying = rememberLibraryNowPlaying()
    val playSpotifyLiked = rememberPlaySpotifyLiked()
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollSignal, gridState)

    var order by rememberEnumPreference(LibraryOrderKey, LibraryOrder.NEWEST)
    var isGridView by rememberPreference(LibraryGridViewKey, false)

    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val spotifyPlaylists by spotifyViewModel.playlists.collectAsStateWithLifecycle()
    val spotifyLikedTotal by spotifyViewModel.likedSongsTotal.collectAsStateWithLifecycle()
    val downloadedCount by viewModel.downloadedCount.collectAsStateWithLifecycle()
    val localCount by viewModel.localCount.collectAsStateWithLifecycle()

    // Mesma fonte da lista "Curtidas" que o atalho abre (YouTube Music, ou Spotify com as do YTM ocultas).
    val hideYtmLikedSongs by rememberPreference(HideYtmLikedSongsKey, defaultValue = false)
    val likedCount by remember(hideYtmLikedSongs) {
        database.likedSongsCount(if (hideYtmLikedSongs) LikeSource.SPOTIFY else LikeSource.YTM)
    }.collectAsStateWithLifecycle(initialValue = 0)

    val entries =
        remember(playlists, spotifyPlaylists, albums, artists, isSpotifyActive, order, query) {
            val shownPlaylists =
                withoutSpotifyMirrorsOfCopies(playlists.filterNot { it.playlist.isHidden }) { it.playlist }
                    .filterNot { it.playlist.name.contains("episode", ignoreCase = true) }
            // A playlist do Spotify que já tem cópia no app aparece uma vez só (a cópia).
            val accountPlaylists =
                if (isSpotifyActive) {
                    visibleSpotifyLibraryPlaylists(
                        playlists = spotifyPlaylists,
                        filter = PlaylistSourceFilter.ALL,
                        query = "",
                        copiedSpotifyIds = copiedSpotifyPlaylistIds(playlists.map { it.playlist }),
                    )
                } else {
                    emptyList()
                }
            orderedLibrary(
                entries =
                    shownPlaylists.map(LibraryEntry::AppPlaylist) +
                        accountPlaylists.map(LibraryEntry::AccountPlaylist) +
                        albums.map(LibraryEntry::SavedAlbum) +
                        artists.map(LibraryEntry::FollowedArtist),
                order = order,
                query = query,
            ).distinctBy { it.key }
        }
    val isSearching = query.isNotBlank()
    val foundSongs = if (isSearching) rememberFoundSongs(query).take(SEARCH_SONG_LIMIT) else emptyList()
    val songListPlayer = rememberSongListPlayer(foundSongs)
    val spotifyLikedTitle = stringResource(R.string.spotify_liked_songs)
    val showSpotifyLiked = isSpotifyActive && matchesPlaylistQuery(spotifyLikedTitle, query)

    val shortcuts =
        listOf(
            LibraryShortcut(
                title = stringResource(R.string.library_shortcut_liked),
                detail = pluralStringResource(R.plurals.n_song, likedCount, likedCount),
                iconRes = R.drawable.favorite,
                transformKey = "playlist-liked",
                onClick = { navController.navigate("auto_playlist/liked") },
            ),
            LibraryShortcut(
                title = stringResource(R.string.library_shortcut_downloaded),
                detail = pluralStringResource(R.plurals.n_song, downloadedCount, downloadedCount),
                iconRes = R.drawable.offline,
                onClick = { navController.navigate("auto_playlist/downloaded") },
            ),
            LibraryShortcut(
                title = stringResource(R.string.library_shortcut_on_device),
                detail = pluralStringResource(R.plurals.n_song, localCount, localCount),
                iconRes = R.drawable.snippet_folder,
                onClick = { navController.navigate("local_songs") },
            ),
            LibraryShortcut(
                title = stringResource(R.string.library_shortcut_recent),
                detail = stringResource(R.string.history),
                iconRes = R.drawable.history,
                onClick = { navController.navigate("history") },
            ),
        )

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = viewModel::syncAllLibrary,
        modifier = Modifier.fillMaxSize(),
    ) {
        LibraryGrid(isGridView = isGridView, state = gridState) { layout ->
            if (!isSearching) {
                wideItem("library_shortcuts", layout) {
                    LibraryShortcuts(shortcuts, layout, Modifier.padding(top = 4.dp, bottom = 8.dp))
                }
            }
            wideItem("library_controls", layout) {
                LibraryControls(
                    sortLabel = order.label(),
                    options =
                        LibraryOrder.entries.map { option ->
                            LibrarySortOption(option.label(), option == order) { order = option }
                        },
                    margin = layout.margin,
                ) {
                    LibraryViewModeButton(isGridView) { isGridView = it }
                }
            }
            if (showSpotifyLiked) {
                wideItem("spotify_liked_songs", layout) {
                    SpotifyLikedItem(
                        total = spotifyLikedTotal,
                        layout = layout,
                        nowPlaying = nowPlaying,
                        onOpen = { navController.navigate("spotify_liked_songs") },
                        onPlay = playSpotifyLiked,
                    )
                }
            }
            items(entries, key = { it.key }, contentType = { "library_entry" }) { entry ->
                LibraryEntryItem(entry, layout, nowPlaying, actions)
            }
            itemsIndexed(
                foundSongs,
                key = { _, song -> "song:${song.id}" },
                span = { _, _ -> GridItemSpan(maxLineSpan) },
                contentType = { _, _ -> CONTENT_TYPE_SONG },
            ) { index, song ->
                LibrarySongRow(song, layout, nowPlaying, actions) { songListPlayer(index) }
            }
            if (entries.isEmpty() && foundSongs.isEmpty() && !showSpotifyLiked) {
                emptyItem(
                    layout = layout,
                    query = query,
                    iconRes = R.drawable.library_music,
                    titleRes = R.string.library_empty_title,
                    detailRes = R.string.library_empty_detail,
                )
            }
        }
    }
}

@Composable
private fun LibraryOrder.label(): String =
    stringResource(
        when (this) {
            LibraryOrder.NEWEST -> R.string.library_order_newest
            LibraryOrder.OLDEST -> R.string.library_order_oldest
            LibraryOrder.NAME -> R.string.sort_a_to_z
            LibraryOrder.NAME_DESCENDING -> R.string.sort_z_to_a
        },
    )
