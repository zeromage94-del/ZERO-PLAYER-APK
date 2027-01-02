/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:Suppress("UNUSED_EXPRESSION")

package re.muwmix.yuma.ui.screens.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.NavigationTitle
import re.muwmix.yuma.ui.component.YouTubeGridItem
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.shimmer.GridItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.component.shimmer.TextPlaceholder
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.YouTubeAlbumMenu
import re.muwmix.yuma.ui.menu.YouTubeArtistMenu
import re.muwmix.yuma.ui.menu.YouTubePlaylistMenu
import re.muwmix.yuma.ui.menu.YouTubeSongMenu
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.screens.browse.YouTubeBrowseUiState
import re.muwmix.yuma.ui.screens.browse.YouTubeBrowseViewModel
import re.muwmix.yuma.ui.screens.browse.youtubeBrowseSongGridItem
import re.muwmix.yuma.ui.utils.SnapLayoutInfoProvider
import re.muwmix.yuma.ui.utils.backToMain

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun YouTubeBrowseScreen(
    navController: NavController,
    viewModel: YouTubeBrowseViewModel = hiltViewModel(),
) {
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val coroutineScope = rememberCoroutineScope()



    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    val title = (uiState as? YouTubeBrowseUiState.Success)?.result?.title.orEmpty()
                    Text(title)
                },
                navigationIcon = {
                    re.muwmix.yuma.ui.component.YumaBackButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { paddingValues ->
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
        ) {
            when (val state = uiState) {
                YouTubeBrowseUiState.Loading -> {
                    ShimmerHost(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextPlaceholder(
                            height = 36.dp,
                            modifier =
                                Modifier
                                    .padding(12.dp)
                                    .width(250.dp),
                        )
                        LazyRow {
                            items(4) {
                                GridItemPlaceHolder()
                            }
                        }
                    }
                }

                YouTubeBrowseUiState.Empty -> {
                    ZeroStatePanel(
                        title = stringResource(R.string.no_results_found),
                        iconRes = R.drawable.music_note,
                        action = ZeroStateAction(stringResource(R.string.retry), onClick = viewModel::retry),
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                is YouTubeBrowseUiState.Error -> {
                    ZeroStatePanel(
                        title = stringResource(state.messageResId),
                        iconRes = R.drawable.error,
                        message = stringResource(R.string.state_error_hint),
                        kind = ZeroStateKind.Error,
                        action = ZeroStateAction(stringResource(R.string.retry), onClick = viewModel::retry),
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                is YouTubeBrowseUiState.Success -> {
                    val browseResult = state.result
                    val horizontalLazyGridItemWidthFactor = if (maxWidth * 0.475f >= 320.dp) 0.475f else 0.9f
                    val lazyGridState = rememberLazyGridState()
                    val snapLayoutInfoProvider =
                        remember(lazyGridState) {
                            SnapLayoutInfoProvider(
                                lazyGridState = lazyGridState,
                                positionInLayout = { layoutSize, itemSize ->
                                    (layoutSize * horizontalLazyGridItemWidthFactor / 2f - itemSize / 2f)
                                },
                            )
                        }
                    LazyColumn(
                        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                    ) {
                        browseResult.items.forEachIndexed { index, section ->
                            if (section.items.isNotEmpty()) {
                                val sectionKey = section.title ?: "browse_section_$index"

                                section.title?.let { title ->
                                    item(
                                        key = "title_$sectionKey",
                                        contentType = "section_title",
                                    ) {
                                        NavigationTitle(title)
                                    }
                                }

                                if (section.items.all { item -> item is SongItem }) {
                                    youtubeBrowseSongGridItem(
                                        sectionItems = section.items,
                                        lazyGridState = lazyGridState,
                                        snapLayoutInfoProvider = snapLayoutInfoProvider,
                                        mediaMetadata = mediaMetadata,
                                        isPlaying = isPlaying,
                                        menuState = menuState,
                                        navController = navController,
                                        playerConnection = playerConnection,
                                        sectionKey = "grid_$sectionKey",
                                    )
                                } else {
                                    item(
                                        key = "row_$sectionKey",
                                        contentType = "media_row",
                                    ) {
                                        LazyRow {
                                            items(
                                                items = section.items,
                                                key = { it.id },
                                                contentType = { it::class.java.simpleName },
                                            ) { item ->
                                                YouTubeGridItem(
                                                    item = item,
                                                    isActive =
                                                        when (item) {
                                                            is AlbumItem -> mediaMetadata?.album?.id == item.id
                                                            else -> false
                                                        },
                                                    isPlaying = isPlaying,
                                                    coroutineScope = coroutineScope,
                                                    modifier =
                                                        Modifier
                                                            .containerTransformSource(
                                                                key =
                                                                    when (item) {
                                                                        is AlbumItem -> "album-${item.id}"
                                                                        is ArtistItem -> "artist-${item.id}"
                                                                        is PlaylistItem -> "playlist-${item.id}"
                                                                        else -> null
                                                                    },
                                                                coverUrl = item.thumbnail,
                                                            )
                                                            .combinedClickable(
                                                                role = Role.Button,
                                                                onClick = {
                                                                    when (item) {
                                                                        is AlbumItem -> navController.navigate("album/${item.id}")
                                                                        is ArtistItem -> navController.navigate("artist/${item.id}")
                                                                        is PlaylistItem -> navController.navigate("online_playlist/${item.id}")
                                                                        else -> Unit
                                                                    }
                                                                },
                                                                onLongClick = {
                                                                    haptics.longPress()
                                                                    menuState.show {
                                                                        when (item) {
                                                                            is SongItem -> YouTubeSongMenu(
                                                                                song = item,
                                                                                navController = navController,
                                                                                onDismiss = menuState::dismiss,
                                                                            )
                                                                            is AlbumItem -> YouTubeAlbumMenu(
                                                                                albumItem = item,
                                                                                navController = navController,
                                                                                onDismiss = menuState::dismiss,
                                                                            )
                                                                            is ArtistItem -> YouTubeArtistMenu(
                                                                                artist = item,
                                                                                onDismiss = menuState::dismiss,
                                                                            )
                                                                            is PlaylistItem -> YouTubePlaylistMenu(
                                                                                playlist = item,
                                                                                coroutineScope = coroutineScope,
                                                                                onDismiss = menuState::dismiss,
                                                                            )
                                                                            else -> Unit
                                                                        }
                                                                    }
                                                                },
                                                            )
                                                            .animateItem(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
