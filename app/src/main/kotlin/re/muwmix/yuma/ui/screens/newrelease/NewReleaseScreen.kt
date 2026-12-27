/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.newrelease

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.GridThumbnailHeight
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.YumaCollapsingScaffold
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.rememberCollapseProgress
import re.muwmix.yuma.ui.component.shimmer.GridItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.YouTubeAlbumMenu
import re.muwmix.yuma.ui.screens.newrelease.NewReleaseGridContent
import re.muwmix.yuma.ui.screens.newrelease.NewReleaseTab
import re.muwmix.yuma.ui.screens.newrelease.NewReleaseUiState
import re.muwmix.yuma.ui.screens.newrelease.NewReleaseViewModel
import re.muwmix.yuma.ui.utils.backToMain

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NewReleaseScreen(
    navController: NavController,
    viewModel: NewReleaseViewModel = hiltViewModel(),
) {
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableStateOf(NewReleaseTab.All) }
    val gridState = rememberLazyGridState()
    val collapseProgressState = rememberCollapseProgress(gridState)

    YumaCollapsingScaffold(
        title = stringResource(R.string.new_releases),
        onBack = navController::navigateUp,
        onBackLongClick = navController::backToMain,
        progressProvider = { collapseProgressState.value },
    ) { headerPadding ->
        val insetsPadding =
            LocalPlayerAwareWindowInsets.current
                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                .asPaddingValues()
        val layoutDirection = LocalLayoutDirection.current
        val paddingValues =
            PaddingValues(
                start = insetsPadding.calculateStartPadding(layoutDirection),
                top = headerPadding.calculateTopPadding(),
                end = insetsPadding.calculateEndPadding(layoutDirection),
                bottom = insetsPadding.calculateBottomPadding(),
            )
        AnimatedContent(
            targetState = uiState,
            transitionSpec = {
                fadeIn(tween(300)) togetherWith fadeOut(tween(150))
            },
            modifier = Modifier.fillMaxSize(),
            label = "NewReleaseContent",
        ) { state ->
            when (state) {
                NewReleaseUiState.Loading -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
                        contentPadding = paddingValues,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(12) {
                            ShimmerHost {
                                GridItemPlaceHolder(fillMaxWidth = true)
                            }
                        }
                    }
                }

                is NewReleaseUiState.Success -> {
                    NewReleaseGridContent(
                        content = state.content,
                        selectedTab = selectedTab,
                        onTabSelected = { selectedTab = it },
                        paddingValues = paddingValues,
                        activeAlbumId = mediaMetadata?.album?.id,
                        isPlaying = isPlaying,
                        coroutineScope = coroutineScope,
                        onReleaseClick = { album -> navController.navigate("album/${album.id}") },
                        onReleaseLongClick = { album ->
                            haptics.longPress()
                            menuState.show {
                                YouTubeAlbumMenu(
                                    albumItem = album,
                                    navController = navController,
                                    onDismiss = menuState::dismiss,
                                )
                            }
                        },
                        onRefresh = viewModel::retry,
                        gridState = gridState,
                    )
                }

                NewReleaseUiState.Error -> {
                    ZeroStatePanel(
                        title = stringResource(R.string.new_releases_unavailable_title),
                        iconRes = R.drawable.error,
                        message = stringResource(R.string.new_releases_unavailable_desc),
                        kind = ZeroStateKind.Error,
                        action = ZeroStateAction(stringResource(R.string.retry), onClick = viewModel::retry),
                        modifier = Modifier.fillMaxSize().padding(paddingValues),
                    )
                }

                NewReleaseUiState.Empty -> {
                    ZeroStatePanel(
                        title = stringResource(R.string.no_releases_found),
                        iconRes = R.drawable.album,
                        action = ZeroStateAction(stringResource(R.string.retry), onClick = viewModel::retry),
                        modifier = Modifier.fillMaxSize().padding(paddingValues),
                    )
                }
            }
        }
    }
}
