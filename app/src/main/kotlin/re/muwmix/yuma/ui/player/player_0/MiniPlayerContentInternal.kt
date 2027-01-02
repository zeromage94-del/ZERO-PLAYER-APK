package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.flow.StateFlow
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.MiniPlayerHeight
import re.muwmix.yuma.ui.component.MarqueeText
import re.muwmix.yuma.ui.component.quality.ZeroQualityBadge
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.motion.enterOnChange
import re.muwmix.yuma.ui.player.player_0.buttons.MiniPlayerButtons
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.zeroPalette
import re.muwmix.yuma.ui.theme.zeroShape

internal val MiniPlayerCoverSize = 44.dp

/** Margem da capa dentro do mini-player, igual nos lados e no topo. A transição da capa parte daqui. */
internal val MiniPlayerCoverInset = 10.dp

// Abaixo desta largura três botões e o selo não deixam espaço para o nome da música (decisão D8).
private const val PREVIOUS_BUTTON_MIN_WIDTH_DP = 400

// Com letra maior que isto duas linhas não cabem na altura fixa: fica só o título.
private const val SINGLE_LINE_FONT_SCALE = 1.6f

@Composable
internal fun MiniPlayerContentInternal(
    state: PlayerUiState,
    playbackProgress: StateFlow<Long>,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    onMediaAreaClick: () -> Unit,
    isVisible: Boolean = true,
) {
    val haptics = rememberYumaHaptics()
    val colors = MaterialTheme.colorScheme
    var progressMs by remember { mutableLongStateOf(playbackProgress.value) }

    LaunchedEffect(isVisible, playbackProgress) {
        if (!isVisible) return@LaunchedEffect

        playbackProgress.collect { progressMs = it }
    }

    val durationMs by rememberUpdatedState(state.durationMs)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(MiniPlayerHeight)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = stringResource(R.string.mini_player_open),
                onClick = {
                    haptics.click()
                    onMediaAreaClick()
                },
            )
            .padding(start = MiniPlayerCoverInset, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniPlayerCover(state)

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            MarqueeText(
                text = state.title,
                style = TextStyle(
                    fontFamily = LocalArchiveTuneFontFamily.current,
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                modifier = Modifier.enterOnChange(state.title, from = 12.dp),
                isVisible = isVisible,
            )
            if (LocalDensity.current.fontScale < SINGLE_LINE_FONT_SCALE) {
                MiniPlayerSubtitle(state = state, isVisible = isVisible)
            }
        }

        val containerWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        MiniPlayerButtons(
            state = state,
            progress = { if (durationMs > 0L) progressMs.toFloat() / durationMs else 0f },
            showPrevious = containerWidthDp >= PREVIOUS_BUTTON_MIN_WIDTH_DP.dp,
            onAction = onAction,
            contentColor = colors.onSurface,
            accentColor = colors.primary,
        )
    }
}

/** Selo e artista; enquanto carrega ou quando não tocou, o estado no lugar deles. */
@Composable
private fun MiniPlayerSubtitle(
    state: PlayerUiState,
    isVisible: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val hasFailed = state.playbackError != null
    val text = when {
        hasFailed -> stringResource(R.string.mini_player_failed)
        state.isLoading -> stringResource(R.string.mini_player_loading)
        else -> state.artist
    }
    Row(
        modifier = Modifier.padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        state.signal.quality?.takeIf { !hasFailed && !state.isLoading }?.let { quality ->
            ZeroQualityBadge(
                quality = quality,
                palette = zeroPalette(),
            )
        }
        MarqueeText(
            text = text,
            style = TextStyle(
                fontFamily = LocalArchiveTuneFontFamily.current,
                color = if (hasFailed) colors.error else colors.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            maxLines = 1,
            isVisible = isVisible,
        )
    }
}

@Composable
private fun MiniPlayerCover(state: PlayerUiState) {
    val context = LocalContext.current
    val coverMorphState = LocalCoverMorphState.current
    Box(
        modifier = Modifier
            .size(MiniPlayerCoverSize)
            .graphicsLayer { alpha = if (coverMorphState?.isMorphActive() == true) 0f else 1f }
            .clip(if (LocalZeroSkin.current == ZeroSkin.ECLIPSE) CircleShape else zeroShape(ZeroRadius.Small)),
    ) {
        Crossfade(
            targetState = state.coverUrl.takeIf { it.isNotBlank() },
            animationSpec = tween(350),
            label = "MiniCoverCrossfade",
        ) { url ->
            if (url == null) {
                Image(
                    painter = painterResource(id = state.placeholderResId),
                    contentDescription = stringResource(R.string.mini_album_art),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                val request = remember(url) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(144)
                        .allowHardware(true)
                        .memoryCacheKey("mini:$url")
                        .diskCacheKey("mini:$url")
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.mini_album_art),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    error = painterResource(id = state.placeholderResId),
                )
            }
        }
    }
}
