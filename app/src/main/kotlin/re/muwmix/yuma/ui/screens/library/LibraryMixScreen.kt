/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.EnableSpotifyKey
import re.muwmix.yuma.constants.LibraryFilter
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyAccountViewModel
import re.muwmix.yuma.spotify.SpotifyLikedSongsQueue
import re.muwmix.yuma.spotify.SpotifyLibraryViewModel
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.rememberPreference
import androidx.navigation.compose.currentBackStackEntryAsState
import re.muwmix.yuma.constants.HideYtmLikedSongsKey
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.menu.SpotifyCollectionAction
import re.muwmix.yuma.ui.menu.SpotifyPlaylistMenu
import re.muwmix.yuma.ui.menu.loadSpotifyPlaylistTracks
import re.muwmix.yuma.ui.menu.runSpotifyCollectionAction

@Composable
fun LibraryMixScreen(
    navController: NavController,
    filterContent: (@Composable () -> Unit)?,
    selectedTagIds: Set<String>,
    onTabSelected: (LibraryFilter) -> Unit,
    viewModel: LibraryMixViewModel = hiltViewModel(),
    spotifyLibraryViewModel: SpotifyLibraryViewModel = hiltViewModel(),
    spotifyAccountViewModel: SpotifyAccountViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val coroutineScope = rememberCoroutineScope()
    val database = LocalDatabase.current

    // Mesma fonte da lista "Curtidas" que o atalho abre (YouTube Music, ou Spotify com as do YTM ocultas):
    // antes o número contava só as do YouTube Music mesmo quando a lista mostrava as do Spotify.
    val hideYtmLikedSongs by rememberPreference(HideYtmLikedSongsKey, defaultValue = false)
    val likedSongsCount by remember(hideYtmLikedSongs) {
        database.likedSongsCount(if (hideYtmLikedSongs) LikeSource.SPOTIFY else LikeSource.YTM)
    }.collectAsStateWithLifecycle(initialValue = 0)
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val lazyListState = rememberLazyListState()
    // Tocar de novo na aba Biblioteca volta ao topo, como nas outras abas.
    val backStackEntry by navController.currentBackStackEntryAsState()
    val scrollToTop by (
        backStackEntry?.savedStateHandle?.getStateFlow("scrollToTop", false)
            ?: kotlinx.coroutines.flow.MutableStateFlow(false)
    ).collectAsStateWithLifecycle()
    LaunchedEffect(scrollToTop) {
        if (scrollToTop) {
            lazyListState.animateScrollToItem(0)
            backStackEntry?.savedStateHandle?.set("scrollToTop", false)
        }
    }

    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val topMixesUiState by viewModel.topMixesUiState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.ensureInitialTopMixes()
        viewModel.topMixEvents.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    val spotifyPlaylists by spotifyLibraryViewModel.playlists.collectAsStateWithLifecycle()
    val spotifyAccountState by spotifyAccountViewModel.uiState.collectAsStateWithLifecycle()
    val likedSongsTotal by spotifyLibraryViewModel.likedSongsTotal.collectAsStateWithLifecycle()
    val (enableSpotify) = rememberPreference(EnableSpotifyKey, true)
    val spDc by rememberPreference(SpotifySpDcKey, defaultValue = "")
    val isSpotifyActive = enableSpotify && (spotifyAccountState.isAuthenticated || spDc.isNotBlank())

    val filteredPlaylistIds by database
        .playlistIdsByTags(
            if (selectedTagIds.isEmpty()) emptyList() else selectedTagIds.toList(),
        ).collectAsStateWithLifecycle(initialValue = emptyList())

    val visiblePlaylists =
        remember(playlists, selectedTagIds, filteredPlaylistIds) {
            withoutSpotifyMirrorsOfCopies(playlists) { it.playlist }.filter { playlist ->
                val name = playlist.playlist.name
                val matchesName = !name.contains("episode", ignoreCase = true)
                val matchesTags = selectedTagIds.isEmpty() || playlist.id in filteredPlaylistIds
                matchesName && matchesTags
            }
        }
    // A playlist do Spotify que já tem cópia no app aparece uma vez só (a cópia).
    val visibleSpotifyPlaylists =
        remember(isSpotifyActive, spotifyPlaylists, playlists) {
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
        }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.syncAllLibrary() },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = lazyListState,
            verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
            contentPadding = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom).asPaddingValues(),
            modifier = Modifier.fillMaxSize(),
        ) {
            shortcutsSection(
                likedSongsCount = likedSongsCount,
                onOpenLiked = { navController.navigate("auto_playlist/liked") },
                onOpenDownloads = { navController.navigate("auto_playlist/downloaded") },
                onOpenCache = { navController.navigate("cache_playlist/cached") },
                onOpenLocal = { navController.navigate("local_songs") },
            )

            item(key = "smart_playlists_strip") {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = stringResource(R.string.smart_playlists),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                    )
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        re.muwmix.yuma.library.SmartPlaylistPreset.entries.forEach { preset ->
                            re.muwmix.yuma.ui.component.YumaChip(
                                label = stringResource(preset.titleRes),
                                selected = false,
                                onClick = { navController.navigate("smart_playlist/${preset.id}") },
                            )
                        }
                    }
                }
            }

            item(key = "ai_playlist") {
                AiPlaylistCard(
                    onConfigureAi = { navController.navigate(SettingsRoutes.AI_INTEGRATION) },
                    onOpenPlaylist = { playlistId -> navController.navigate("local_playlist/$playlistId") },
                )
            }

            item(key = "discover_unheard") {
                DiscoverUnheardCard(
                    onPlay = { title, songs ->
                        playerConnection.playQueue(ListQueue(title = title, items = songs.map { it.toMediaItem() }))
                    },
                )
            }

            topMixesSection(
                uiState = topMixesUiState,
                onRefreshTopMixes = { viewModel.refreshTopMixes() },
                onConfigureAi = { navController.navigate(SettingsRoutes.AI_INTEGRATION) },
                onPlayMix = { mix ->
                    if (mix.tracks.isNotEmpty()) {
                        playerConnection.playQueue(
                            ListQueue(
                                title = mix.title,
                                items = mix.tracks.map { it.toMediaItem() },
                            ),
                        )
                    }
                },
            )

            // Playlists Row
            playlistsRowSection(
                visiblePlaylists = visiblePlaylists,
                visibleSpotifyPlaylists = visibleSpotifyPlaylists,
                isSpotifyActive = isSpotifyActive,
                likedSongsTotal = likedSongsTotal,
                onOpenPlaylist = { playlist ->
                    if (!playlist.playlist.isEditable && playlist.playlist.browseId?.startsWith("VL") == true &&
                        (playlist.songCount == 0 || playlist.playlist.remoteSongCount == 0)
                    ) {
                        navController.navigate("online_playlist/${playlist.playlist.browseId}")
                    } else {
                        navController.navigate("local_playlist/${playlist.id}")
                    }
                },
                onPlayPlaylist = { playlist ->
                    playerConnection.let { conn ->
                        coroutineScope.launch {
                            database.playlistSongs(playlist.id).firstOrNull()?.let { songs ->
                                if (songs.isNotEmpty()) {
                                    conn.playQueue(
                                        ListQueue(items = songs.map { it.song.toMediaItem() }),
                                    )
                                }
                            }
                        }
                    }
                },
                onPlaySpotifyLiked = {
                    playerConnection.let { conn ->
                        coroutineScope.launch {
                            val preloadTrack = Spotify.likedSongs(limit = 1, offset = 0).getOrNull()?.items?.firstOrNull()?.track
                            val preloadItem = preloadTrack?.let { SpotifyPlaybackResolver.resolveToMetadata(it) }
                            conn.playQueue(
                                SpotifyLikedSongsQueue(
                                    title = resources.getString(R.string.spotify_liked_songs),
                                    preloadItem = preloadItem,
                                ),
                            )
                        }
                    }
                },
                onOpenSpotifyPlaylist = { playlist ->
                    navController.navigate("spotify_playlist/${playlist.id}")
                },
                onSeeAll = { onTabSelected(LibraryFilter.PLAYLISTS) },
                onOpenSpotifyLiked = { navController.navigate("spotify_liked_songs") },
                onPlaySpotifyPlaylist = { playlist ->
                    runSpotifyCollectionAction(
                        scope = coroutineScope,
                        context = context,
                        playerConnection = playerConnection,
                        title = playlist.name,
                        action = SpotifyCollectionAction.PLAY,
                        loadTracks = { loadSpotifyPlaylistTracks(playlist.id) },
                        onDone = {},
                    )
                },
                onSpotifyPlaylistLongClick = { playlist ->
                    haptics.longPress()
                    menuState.show {
                        SpotifyPlaylistMenu(
                            playlist = playlist,
                            navController = navController,
                            onOpen = { navController.navigate("spotify_playlist/${playlist.id}") },
                            onDismiss = menuState::dismiss,
                        )
                    }
                },
            )

            artistsRowSection(
                artists = artists,
                onOpenArtist = { artist ->
                    navController.navigate("artist/${artist.id}")
                },
                onSeeAllArtists = {
                    onTabSelected(LibraryFilter.ARTISTS)
                },
            )
        }
    }
}
