/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import moe.rukamori.archivetune.R

/** Measures every widget shares. */
internal object WidgetDimens {
    val Corner = 28.dp
    val MinTouch = 48.dp
    val PlayingCorner = 16.dp
    val PillPadding = 4.dp
    val PillHeight = MinTouch + PillPadding * 2
    val ProgressHeight = 6.dp
    private val ArtworkCornerSmall = 16.dp
    private val ArtworkCornerLarge = 20.dp

    fun artworkCorner(size: Dp): Dp = if (size < 64.dp) ArtworkCornerSmall else ArtworkCornerLarge
}

/**
 * Main action. Playing: a filled square with the pause icon. Paused: a soft circle with the play icon.
 * The state shows in the shape, the fill and the icon, never in the color alone.
 */
@Composable
internal fun WidgetPlayPauseButton(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    modifier: GlanceModifier = GlanceModifier.size(WidgetDimens.MinTouch),
    iconSize: Dp = 26.dp,
) {
    WidgetControlButton(
        modifier = modifier,
        action = playPauseAction(),
        icon = if (state.isPlaying) R.drawable.pause else R.drawable.play,
        contentDescription = context.getString(if (state.isPlaying) R.string.widget_pause else R.string.play),
        backgroundColor = if (state.isPlaying) palette.accent else palette.primaryContainer,
        contentColor = if (state.isPlaying) palette.onAccent else palette.onPrimaryContainer,
        cornerRadius = if (state.isPlaying) WidgetDimens.PlayingCorner else 30.dp,
        iconSize = iconSize,
    )
}

@Composable
internal fun WidgetSkipButton(
    next: Boolean,
    palette: WidgetPalette,
    context: Context,
    modifier: GlanceModifier = GlanceModifier.size(WidgetDimens.MinTouch),
    filled: Boolean = true,
) {
    WidgetControlButton(
        modifier = modifier,
        action = if (next) skipNextAction() else skipPreviousAction(),
        icon = if (next) R.drawable.skip_next else R.drawable.skip_previous,
        contentDescription = context.getString(if (next) R.string.next else R.string.widget_previous),
        backgroundColor = if (filled) palette.secondaryContainer else ColorProvider(Color.Transparent),
        contentColor = palette.onSecondaryContainer,
        cornerRadius = 26.dp,
    )
}

/** Previous, play or pause, and next in one shape. The main action takes the width that is left. */
@Composable
internal fun WidgetExpressiveControlPill(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    modifier: GlanceModifier = GlanceModifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(WidgetDimens.PillHeight)
                .background(palette.secondaryContainer)
                .cornerRadius(WidgetDimens.PillHeight / 2)
                .padding(WidgetDimens.PillPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetSkipButton(next = false, palette = palette, context = context, filled = false)
        WidgetPlayPauseButton(
            state = state,
            palette = palette,
            context = context,
            modifier = GlanceModifier.defaultWeight().height(WidgetDimens.MinTouch),
            iconSize = 28.dp,
        )
        WidgetSkipButton(next = true, palette = palette, context = context, filled = false)
    }
}

/** Bar of the position in the song. It loses its color while paused. */
@Composable
internal fun WidgetProgressBar(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
) {
    LinearProgressIndicator(
        progress = state.playbackPosition,
        color = if (state.isPlaying) palette.progress else palette.onSurfaceVariant,
        backgroundColor = palette.progressTrack,
        modifier =
            GlanceModifier
                .fillMaxWidth()
                .height(WidgetDimens.ProgressHeight)
                .cornerRadius(WidgetDimens.ProgressHeight / 2),
    )
}

@Composable
internal fun WidgetTrackText(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    modifier: GlanceModifier = GlanceModifier,
    titleSize: TextUnit = 15.sp,
    artistSize: TextUnit = 12.sp,
    titleLines: Int = 1,
) {
    Column(
        modifier = modifier,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            text = state.title,
            style = TextStyle(color = palette.onSurface, fontSize = titleSize, fontWeight = FontWeight.Bold),
            maxLines = titleLines,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = state.artist,
            style = TextStyle(color = palette.onSurfaceVariant, fontSize = artistSize),
            maxLines = 1,
        )
    }
}

/** Cover and names above, the controls below and the position at the end when there is room for it. */
@Composable
internal fun WidgetPlayerPanel(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    innerHeight: Dp,
) {
    val showProgress = state.playbackPosition > 0f && innerHeight >= 128.dp
    val controlsHeight = WidgetDimens.PillHeight + if (showProgress) 16.dp else 0.dp
    val artworkSize = (innerHeight - controlsHeight - 8.dp).coerceIn(WidgetDimens.MinTouch, 72.dp)

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetArtwork(
                artPath = state.artPath,
                context = context,
                contentDescription = context.getString(R.string.album_cover_desc),
                targetSize = artworkSize,
                cornerRadius = WidgetDimens.artworkCorner(artworkSize),
                palette = palette,
                modifier = GlanceModifier.size(artworkSize),
            )
            Spacer(GlanceModifier.width(12.dp))
            WidgetTrackText(
                state = state,
                palette = palette,
                modifier = GlanceModifier.defaultWeight(),
                titleSize = 16.sp,
                artistSize = 13.sp,
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        WidgetExpressiveControlPill(state = state, palette = palette, context = context)
        if (showProgress) {
            Spacer(GlanceModifier.height(10.dp))
            WidgetProgressBar(state = state, palette = palette)
        }
    }
}

/** Nothing is playing. The whole widget opens the app, so this only says it. */
@Composable
internal fun WidgetEmptyState(
    palette: WidgetPalette,
    context: Context,
    stacked: Boolean,
    modifier: GlanceModifier = GlanceModifier.fillMaxSize(),
) {
    val title = context.getString(R.string.no_track_playing)
    val hint = context.getString(R.string.widget_tap_to_open)
    if (stacked) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetEmptyIcon(palette)
            Spacer(GlanceModifier.height(10.dp))
            WidgetEmptyText(title, hint, palette, TextAlign.Center)
        }
    } else {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            WidgetEmptyIcon(palette)
            Spacer(GlanceModifier.width(14.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                WidgetEmptyText(title, hint, palette, TextAlign.Start)
            }
        }
    }
}

@Composable
private fun WidgetEmptyIcon(palette: WidgetPalette) {
    Box(
        modifier =
            GlanceModifier
                .size(52.dp)
                .background(palette.primaryContainer)
                .cornerRadius(26.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.music_note),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.onPrimaryContainer),
            modifier = GlanceModifier.size(26.dp),
        )
    }
}

@Composable
private fun WidgetEmptyText(
    title: String,
    hint: String,
    palette: WidgetPalette,
    align: TextAlign,
) {
    Text(
        text = title,
        style = TextStyle(color = palette.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = align),
        maxLines = 2,
    )
    Spacer(GlanceModifier.height(2.dp))
    Text(
        text = hint,
        style = TextStyle(color = palette.onSurfaceVariant, fontSize = 12.sp, textAlign = align),
        maxLines = 2,
    )
}
