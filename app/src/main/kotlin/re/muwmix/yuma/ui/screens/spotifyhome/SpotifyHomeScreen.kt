/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.spotifyhome

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.spotify.SectionType
import re.muwmix.yuma.spotify.SpotifyHomeAction
import re.muwmix.yuma.spotify.SpotifyHomeNavigationEvent
import re.muwmix.yuma.spotify.SpotifyHomeScreenState
import re.muwmix.yuma.spotify.SpotifyHomeViewModel
import re.muwmix.yuma.spotify.SpotifyTracksQueue
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyImage
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTracksRef
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SpotifyAlbumMenu
import re.muwmix.yuma.ui.menu.SpotifyArtistMenu
import re.muwmix.yuma.ui.menu.SpotifyCollectionAction
import re.muwmix.yuma.ui.menu.SpotifyPlaylistMenu
import re.muwmix.yuma.ui.menu.SpotifyTrackMenu
import re.muwmix.yuma.ui.menu.loadSpotifyAlbumTracks
import re.muwmix.yuma.ui.menu.loadSpotifyPlaylistTracks
import re.muwmix.yuma.ui.menu.runSpotifyCollectionAction
import re.muwmix.yuma.ui.navigation.openRoute
import re.muwmix.yuma.ui.scaffold.BindHeaderScroll
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.screens.home.HomeSectionHeader
import re.muwmix.yuma.ui.screens.home.HomeSkeleton
import re.muwmix.yuma.ui.screens.home.HomeStatePane
import re.muwmix.yuma.ui.screens.home.arrangeSpotifySections
import re.muwmix.yuma.ui.screens.home.sectionSpacer
import re.muwmix.yuma.ui.screens.spotifyhome.SpotifyAlbumSectionRow
import re.muwmix.yuma.ui.screens.spotifyhome.SpotifyArtistSectionRow
import re.muwmix.yuma.ui.screens.spotifyhome.SpotifyPlaylistSectionRow
import re.muwmix.yuma.ui.screens.spotifyhome.SpotifyRecentPanel
import re.muwmix.yuma.ui.screens.spotifyhome.SpotifyTrackSectionRow
import re.muwmix.yuma.ui.screens.spotifyhome.resolveSpotifySectionTitle
import re.muwmix.yuma.utils.LikeSourceResolver

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun SpotifyHomeScreen(
    navController: NavController,
    sourceSelector: @Composable () -> Unit,
    headerScrollConnection: NestedScrollConnection? = null,
    viewModel: SpotifyHomeViewModel = hiltViewModel(),
    onSwitchToYoutube: () -> Unit = {}
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val database = playerConnection.service.database
    val syncUtils = playerConnection.service.syncUtils
    val likedKeys by remember(database) {
        database.likedSpotifyTrackKeys().map { it.toSet() }
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val playingFrom by playerConnection.queueTitle.collectAsStateWithLifecycle()
    val activeTrackId = LikeSourceResolver.extractCleanSpotifyId(mediaMetadata?.spotifyTrackId)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val downloadLauncher = re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher()
    re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs(downloadLauncher)
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    val play: (String, suspend () -> List<SpotifyTrack>) -> Unit = { title, loadTracks ->
        runSpotifyCollectionAction(
            scope = scope,
            context = context,
            playerConnection = playerConnection,
            title = title,
            action = SpotifyCollectionAction.PLAY,
            loadTracks = loadTracks,
            onDone = {},
        )
    }
    val onPlayAlbum: (SpotifyAlbum) -> Unit = { album -> play(album.name) { loadSpotifyAlbumTracks(album.id) } }
    val onPlayPlaylist: (SpotifyPlaylist) -> Unit = { playlist -> play(playlist.name) { loadSpotifyPlaylistTracks(playlist.id) } }
    BindHeaderScroll(
        connection = headerScrollConnection,
        lazyListState = lazyListState,
        hasCollapsibleHeader = false,
    )

    LaunchedEffect(viewModel) {
        // The ViewModel outlives a switch to the default home: after a new login it has to load again.
        if ((viewModel.screenState.value as? SpotifyHomeScreenState.Error)?.notAuthenticated == true) {
            viewModel.onAction(SpotifyHomeAction.Refresh)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.navigationEvents.collect { event ->
            when (event) {
                is SpotifyHomeNavigationEvent.OpenArtist -> navController.navigate("artist/${event.id}")
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (headerScrollConnection != null) {
                    Modifier.nestedScroll(headerScrollConnection)
                } else {
                    Modifier
                }
            )
    ) {
        when (val state = screenState) {
            SpotifyHomeScreenState.Loading -> {
                HomeSkeleton(header = sourceSelector)
            }
            SpotifyHomeScreenState.Empty -> {
                HomeStatePane(
                    title = stringResource(R.string.no_results_found),
                    iconRes = R.drawable.music_note,
                    action = ZeroStateAction(stringResource(R.string.retry)) { viewModel.onAction(SpotifyHomeAction.Refresh) },
                    header = sourceSelector,
                )
            }
            is SpotifyHomeScreenState.Error -> {
                if (state.notAuthenticated == true) {
                    HomeStatePane(
                        title = stringResource(R.string.spotify_not_connected),
                        iconRes = R.drawable.account,
                        action = ZeroStateAction(stringResource(R.string.home_switch_to_yt), onClick = onSwitchToYoutube),
                        header = sourceSelector,
                    )
                } else {
                    HomeStatePane(
                        title = stringResource(state.messageResId),
                        iconRes = R.drawable.error,
                        message = stringResource(R.string.state_error_hint),
                        kind = ZeroStateKind.Error,
                        action = ZeroStateAction(stringResource(R.string.retry)) { viewModel.onAction(SpotifyHomeAction.Refresh) },
                        secondaryAction =
                            ZeroStateAction(stringResource(R.string.state_open_downloads)) {
                                navController.openRoute(Screens.Downloads.route)
                            },
                        header = sourceSelector,
                    )
                }
            }
            is SpotifyHomeScreenState.Success -> {
                ExpressivePullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = { viewModel.onAction(SpotifyHomeAction.Refresh) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val sections = remember(state.sections) { arrangeSpotifySections(state.sections) }
                    // Os artistas entram depois das playlists feitas para a conta, ou antes de tudo sem elas.
                    val artistsPosition = if (sections.firstOrNull()?.value?.type == SectionType.PLAYLISTS && sections.size > 1) 1 else 0
                    val openArtistMenu: (SpotifyArtist) -> Unit = { artist ->
                        haptics.longPress()
                        menuState.show {
                            SpotifyArtistMenu(
                                artist = artist,
                                navController = navController,
                                onOpen = { viewModel.onAction(SpotifyHomeAction.ArtistClick(artist)) },
                                onDismiss = menuState::dismiss,
                            )
                        }
                    }
                    val frequentArtists: LazyListScope.() -> Unit = {
                        if (state.frequentArtists.isNotEmpty()) {
                            sectionSpacer("spotify_frequent_artists")
                            item(key = "spotify_frequent_artists_title", contentType = "section_header") {
                                HomeSectionHeader(
                                    title = stringResource(R.string.spotify_frequently_listened),
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            item(key = "spotify_frequent_artists", contentType = "section_content") {
                                SpotifyArtistSectionRow(
                                    artists = state.frequentArtists,
                                    onArtistClick = { artist -> viewModel.onAction(SpotifyHomeAction.ArtistClick(artist)) },
                                    onArtistLongClick = openArtistMenu,
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }

                    LazyColumn(
                        state = lazyListState,
                        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item(key = "home_source", contentType = "source_selector") { sourceSelector() }

                        item(key = "spotify_recent_panel", contentType = "recent_panel") {
                            SpotifyRecentPanel(
                                recentItems = state.recentItems,
                                playingFrom = playingFrom,
                                onPlaylistClick = { playlist -> navController.navigate("spotify_playlist/${playlist.id}") },
                                onAlbumClick = { album -> navController.navigate("spotify_album/${album.id}") },
                                onPlaylistLongClick = { recent ->
                                    haptics.longPress()
                                    val playlist = SpotifyPlaylist(
                                        id = recent.id,
                                        name = recent.title,
                                        images = listOfNotNull(recent.thumbnailUrl?.let { SpotifyImage(url = it) }),
                                        tracks = SpotifyPlaylistTracksRef(total = recent.trackCount),
                                    )
                                    menuState.show {
                                        SpotifyPlaylistMenu(
                                            playlist = playlist,
                                            navController = navController,
                                            onOpen = { navController.navigate("spotify_playlist/${recent.id}") },
                                            onDismiss = menuState::dismiss,
                                        )
                                    }
                                },
                                onAlbumLongClick = { recent ->
                                    haptics.longPress()
                                    val album = SpotifyAlbum(
                                        id = recent.id,
                                        name = recent.title,
                                        artists = recent.artists,
                                        images = listOfNotNull(recent.thumbnailUrl?.let { SpotifyImage(url = it) }),
                                    )
                                    menuState.show {
                                        SpotifyAlbumMenu(
                                            album = album,
                                            navController = navController,
                                            onOpen = { navController.navigate("spotify_album/${recent.id}") },
                                            onDismiss = menuState::dismiss,
                                        )
                                    }
                                },
                                modifier = Modifier.animateItem()
                            )
                        }

                        sections.forEachIndexed { position, (index, section) ->
                            if (position == artistsPosition) frequentArtists()
                            sectionSpacer("spotify_${section.title}_$index")
                            item(
                                key = "spotify_section_title_${section.title}_$index",
                                contentType = "section_header"
                            ) {
                                val resolvedTitle = resolveSpotifySectionTitle(section)
                                HomeSectionHeader(
                                    title = resolvedTitle,
                                    trailingContent =
                                        if (section.type == SectionType.TRACKS && section.tracks.isNotEmpty()) {
                                            {
                                                androidx.compose.material3.IconButton(
                                                    onClick = {
                                                        downloadLauncher.open(
                                                            scope = scope,
                                                            jobId =
                                                                re.muwmix.yuma.ui.screens.playlist.download
                                                                    .spotifyTrackSectionDownloadJobId("${section.title}_$index"),
                                                            name = resolvedTitle,
                                                            loadSeeds = {
                                                                section.tracks.distinctBy { it.id }.map(
                                                                    re.muwmix.yuma.download.DownloadTrackSeed::of,
                                                                )
                                                            },
                                                        )
                                                    },
                                                ) {
                                                    androidx.compose.material3.Icon(
                                                        painter = androidx.compose.ui.res.painterResource(R.drawable.download),
                                                        contentDescription = androidx.compose.ui.res.stringResource(R.string.action_download),
                                                        tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                    modifier = Modifier.animateItem()
                                )
                            }

                            item(
                                key = "spotify_section_content_${section.title}_$index",
                                contentType = "section_content"
                            ) {
                                when (section.type) {
                                    SectionType.TRACKS -> {
                                        // O player mostra este nome em "Tocando de".
                                        val queueTitle = resolveSpotifySectionTitle(section)
                                        SpotifyTrackSectionRow(
                                            tracks = section.tracks,
                                            horizontalItemWidth = 240.dp,
                                            likedKeys = likedKeys,
                                            activeTrackId = activeTrackId,
                                            onToggleLike = { track ->
                                                scope.launch(Dispatchers.IO) {
                                                    SpotifyLibraryMutations.toggleTrackLike(track, database, syncUtils)
                                                }
                                            },
                                            onTrackClick = { track ->
                                                playerConnection.playQueue(
                                                    SpotifyTracksQueue(
                                                        title = queueTitle,
                                                        initialTracks = section.tracks,
                                                        startIndex = section.tracks.indexOf(track),
                                                        totalCount = section.tracks.size,
                                                        hasCustomOrder = true,
                                                    )
                                                )
                                            },
                                            onTrackLongClick = { track ->
                                                haptics.longPress()
                                                menuState.show {
                                                    SpotifyTrackMenu(
                                                        track = track,
                                                        navController = navController,
                                                        onPlay = {
                                                            playerConnection.playQueue(
                                                                SpotifyTracksQueue(
                                                                    title = queueTitle,
                                                                    initialTracks = section.tracks,
                                                                    startIndex = section.tracks.indexOf(track),
                                                                    totalCount = section.tracks.size,
                                                                    hasCustomOrder = true,
                                                                )
                                                            )
                                                        },
                                                        onDismiss = menuState::dismiss,
                                                    )
                                                }
                                            },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                    SectionType.ARTISTS -> {
                                        SpotifyArtistSectionRow(
                                            artists = section.artists,
                                            onArtistClick = { artist -> viewModel.onAction(SpotifyHomeAction.ArtistClick(artist)) },
                                            onArtistLongClick = openArtistMenu,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                    SectionType.ALBUMS -> {
                                        SpotifyAlbumSectionRow(
                                            albums = section.albums,
                                            onAlbumClick = { album -> navController.navigate("spotify_album/${album.id}") },
                                            onPlayAlbum = onPlayAlbum,
                                            onAlbumLongClick = { album ->
                                                haptics.longPress()
                                                menuState.show {
                                                    SpotifyAlbumMenu(
                                                        album = album,
                                                        navController = navController,
                                                        onOpen = { navController.navigate("spotify_album/${album.id}") },
                                                        onDismiss = menuState::dismiss,
                                                    )
                                                }
                                            },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                    SectionType.PLAYLISTS -> {
                                        SpotifyPlaylistSectionRow(
                                            playlists = section.playlists,
                                            onPlaylistClick = { playlist ->
                                                navController.navigate("spotify_playlist/${playlist.id}")
                                            },
                                            onPlayPlaylist = onPlayPlaylist,
                                            onPlaylistLongClick = { playlist ->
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
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }
                        }
                        if (sections.isEmpty()) frequentArtists()
                    }
                }
            }
        }
    }
}
