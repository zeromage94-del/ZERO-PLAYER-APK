/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.component

import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
import androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING
import androidx.media3.exoplayer.offline.Download.STATE_QUEUED
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import re.muwmix.yuma.ui.main.LocalDownloadedTracks
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import kotlin.math.abs
import kotlin.math.roundToInt
import re.muwmix.yuma.ui.motion.DownloadGlyph
import re.muwmix.yuma.ui.theme.zeroShape

@Composable
fun SwipeToSongBox(
    modifier: Modifier = Modifier,
    mediaItem: MediaItem,
    contentBackgroundColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val player = LocalPlayerConnection.current
    SwipeToSongBox(
        modifier = modifier,
        onPlayNext = { player?.playNext(listOf(mediaItem)) },
        onAddToQueue = { player?.addToQueue(listOf(mediaItem)) },
        contentBackgroundColor = contentBackgroundColor,
        content = content,
    )
}

@Composable
fun SwipeToSongBox(
    modifier: Modifier = Modifier,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    contentBackgroundColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val offset = remember { mutableFloatStateOf(0f) }
    val threshold = 300f
    val thresholdDp = remember(density) { with(density) { threshold.toDp() } }
    val resolvedContentBackgroundColor = contentBackgroundColor ?: Color.Transparent

    val dragState =
        rememberDraggableState { delta ->
            offset.floatValue = (offset.floatValue + delta).coerceIn(-threshold, threshold)
        }
    // Só recompõe quando entra/sai do arraste ou inverte direção — nunca a 120 Hz durante o gesto.
    val swipeDirection by remember {
        derivedStateOf {
            val current = offset.floatValue
            when {
                current > 0f -> 1
                current < 0f -> -1
                else -> 0
            }
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = dragState,
                    onDragStopped = {
                        when {
                            offset.floatValue >= threshold -> {
                                onPlayNext()
                                Toast.makeText(ctx, R.string.play_next, Toast.LENGTH_SHORT).show()
                                reset(offset, scope)
                            }

                            offset.floatValue <= -threshold -> {
                                onAddToQueue()
                                Toast.makeText(ctx, R.string.add_to_queue, Toast.LENGTH_SHORT).show()
                                reset(offset, scope)
                            }

                            else -> {
                                reset(offset, scope)
                            }
                        }
                    },
                ),
    ) {
        if (swipeDirection != 0) {
            val isRightSwipe = swipeDirection > 0
            val (iconRes, bg, tint, align) =
                if (isRightSwipe) {
                    Quadruple(
                        R.drawable.playlist_play,
                        MaterialTheme.colorScheme.secondary,
                        MaterialTheme.colorScheme.onSecondary,
                        Alignment.CenterStart,
                    )
                } else {
                    Quadruple(
                        R.drawable.queue_music,
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.onPrimary,
                        Alignment.CenterEnd,
                    )
                }

            Box(
                modifier =
                    Modifier
                        .width(thresholdDp)
                        .height(60.dp)
                        .align(align)
                        .clipToBounds()
                        .graphicsLayer {
                            val current = offset.floatValue
                            alpha = (abs(current) / threshold).coerceIn(0f, 1f)
                            translationX = if (isRightSwipe) {
                                current - threshold
                            } else {
                                threshold + current
                            }
                        }
                        .background(bg),
                contentAlignment = if (isRightSwipe) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = null,
                    modifier =
                        Modifier
                            .padding(horizontal = 24.dp)
                            .size(30.dp)
                            .alpha(0.9f),
                    tint = tint,
                )
            }
        }

        Box(
            modifier =
                Modifier
                    .offset { IntOffset(offset.floatValue.roundToInt(), 0) }
                    .fillMaxWidth()
                    .background(resolvedContentBackgroundColor),
            content = content,
        )
    }
}

private fun reset(
    offset: MutableFloatState,
    scope: CoroutineScope,
) {
    scope.launch {
        animate(
            initialValue = offset.floatValue,
            targetValue = 0f,
            animationSpec = tween(durationMillis = 300),
        ) { value, _ -> offset.floatValue = value }
    }
}

data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)

@Composable
fun ItemFavoriteBadge(modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(R.drawable.favorite),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier =
            modifier
                .size(18.dp)
                .padding(end = 2.dp),
    )
}

@Composable
fun ItemLibraryBadge(modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(R.drawable.library_add_check),
        contentDescription = null,
        modifier =
            modifier
                .size(18.dp)
                .padding(end = 2.dp),
    )
}

/** [state], ou "baixada" quando a mesma música já está no aparelho com outro ID ou em outro álbum. */
@Composable
internal fun rememberDownloadState(
    state: Int?,
    title: String,
    artist: String,
    durationSec: Int?,
    album: String? = null,
): Int? {
    val tracks = LocalDownloadedTracks.current
    val onDevice by remember(tracks, title, artist, durationSec, album) {
        derivedStateOf { tracks.value?.findBestByTitleAndArtist(title, artist, durationSec, album) != null }
    }
    return state ?: if (onDevice) STATE_COMPLETED else null
}

/** Codec do arquivo local correspondente no aparelho (ex.: "flac", "mp3"), se existir. */
@Composable
internal fun rememberDownloadedCodec(
    title: String,
    artist: String,
    durationSec: Int?,
    album: String? = null,
): String? {
    val tracks = LocalDownloadedTracks.current
    val codec by remember(tracks, title, artist, durationSec, album) {
        derivedStateOf {
            tracks.value?.findBestByTitleAndArtist(title, artist, durationSec, album) { it.uri != null }?.codec
        }
    }
    return codec
}

/** Selo visual compacto "FLAC Offline" exibido nas listas (Downloads, Pasta Offline, Busca e Playlists). */
@Composable
fun ItemFlacBadge(
    label: String = "FLAC",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(end = 3.dp)
                .clip(zeroShape(4.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 14.sp,
                ),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun ItemDownloadBadge(
    state: Int?,
    percent: Float = -1f,
    modifier: Modifier = Modifier,
) {
    // Só quem viu o download andar vê o visto ser riscado: numa lista já baixada ele nasce pronto.
    val pending = remember { mutableStateOf(false) }
    if (state == STATE_QUEUED || state == STATE_DOWNLOADING) SideEffect { pending.value = true }
    when (state) {
        STATE_COMPLETED -> if (pending.value) {
            var isDrawn by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { isDrawn = true }
            DownloadGlyph(
                isDone = isDrawn,
                isRunning = false,
                tint = LocalContentColor.current,
                modifier = modifier.padding(end = 2.dp),
                size = 16.dp,
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.offline),
                contentDescription = null,
                modifier =
                    modifier
                        .size(18.dp)
                        .padding(end = 2.dp),
            )
        }

        STATE_QUEUED, STATE_DOWNLOADING -> {
            if (percent > 0f) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = modifier.padding(end = 4.dp),
                ) {
                    CircularProgressIndicator(
                        progress = { percent / 100f },
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Text(
                        text = "${percent.toInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else {
                CircularWavyProgressIndicator(
                    modifier =
                        modifier
                            .size(16.dp)
                            .padding(end = 2.dp),
                )
            }
        }

        else -> { /* no icon */ }
    }
}

@Composable
fun ItemExplicitBadge(modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(R.drawable.explicit),
        contentDescription = null,
        modifier =
            modifier
                .size(18.dp)
                .padding(end = 2.dp),
    )
}
