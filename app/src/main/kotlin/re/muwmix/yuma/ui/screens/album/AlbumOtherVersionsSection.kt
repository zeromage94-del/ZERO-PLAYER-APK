/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.ui.component.NavigationTitle
import re.muwmix.yuma.ui.component.YouTubeGridItem
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.screens.album.AlbumUiState
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.home.HomeLayoutConfig
import re.muwmix.yuma.ui.theme.yumaClickable

@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.albumOtherVersionsSection(
    otherVersions: List<AlbumItem>,
    activeAlbumId: String?,
    isPlaying: Boolean,
    coroutineScope: CoroutineScope,
    onAlbumClick: (String) -> Unit,
    onAlbumLongClick: (AlbumItem) -> Unit,
) {
    if (otherVersions.isNotEmpty()) {
        item(key = ALBUM_KEY_OTHER_VERSIONS_HEADER, contentType = CONTENT_TYPE_ALBUM_OTHER_VERSIONS_HEADER) {
            NavigationTitle(
                title = stringResource(R.string.other_versions),
            )
        }
        item(key = ALBUM_KEY_OTHER_VERSIONS_LIST, contentType = CONTENT_TYPE_ALBUM_OTHER_VERSIONS_LIST) {
            BoxWithConstraints {
                val cardWidth = HomeLayoutConfig.cardWidth(maxWidth)

                LazyRow(
                    contentPadding = PaddingValues(horizontal = HomeLayoutConfig.shelfHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(HomeLayoutConfig.shelfSpacing),
                ) {
                    items(
                        items = otherVersions.distinctBy { it.id },
                        key = { it.id },
                    ) { item ->
                        val haptic = LocalHapticFeedback.current
                        YouTubeGridItem(
                            item = item,
                            isActive = activeAlbumId == item.id,
                            isPlaying = isPlaying,
                            fillMaxWidth = false,
                            thumbnailRatio = 1f,
                            thumbnailHeight = cardWidth,
                            coroutineScope = coroutineScope,
                            modifier =
                                Modifier
                                    .containerTransformSource(
                                        key = "album-${item.id}",
                                        coverUrl = item.thumbnail,
                                    )
                                    .yumaClickable(
                                        pressedScale = 0.96f,
                                        onClick = { onAlbumClick(item.id) },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onAlbumLongClick(item)
                                        },
                                    ).animateItem(),
                        )
                    }
                }
            }
        }
    }
}
fun LazyListScope.albumStatePlaceholders(
    uiState: AlbumUiState,
    topPadding: Dp,
    onRetry: () -> Unit,
) {
    when (uiState) {
        AlbumUiState.Loading,
        AlbumUiState.Content,
        -> item(key = ALBUM_KEY_SHIMMER, contentType = CONTENT_TYPE_ALBUM_SHIMMER) { CollectionSkeleton() }

        AlbumUiState.Empty -> albumEmptyPlaceholder(topPadding)

        is AlbumUiState.Error -> albumErrorPlaceholder(uiState, topPadding, onRetry)
    }
}
fun LazyListScope.albumEmptyPlaceholder(
    topPadding: Dp,
) {
    item(key = ALBUM_KEY_EMPTY, contentType = CONTENT_TYPE_ALBUM_EMPTY) {
        AlbumEmptyContent(topPadding = topPadding)
    }
}
fun LazyListScope.albumErrorPlaceholder(
    state: AlbumUiState.Error,
    topPadding: Dp,
    onRetry: () -> Unit,
) {
    item(key = ALBUM_KEY_ERROR, contentType = CONTENT_TYPE_ALBUM_ERROR) {
        AlbumErrorContent(
            isNotFound = state.isNotFound,
            topPadding = topPadding,
            onRetry = onRetry,
        )
    }
}
