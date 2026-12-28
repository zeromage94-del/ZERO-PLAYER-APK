/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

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
import androidx.glance.action.clickable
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
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.quality.QualityTier
import re.muwmix.yuma.ui.theme.ZeroRadius

/** Measures aligned with [ZeroRadius] so widgets share the app's geometry. */
internal object WidgetDimens {
    val Corner = ZeroRadius.Sheet
    val InnerCorner = 23.dp
    val CardCorner = ZeroRadius.Large
    val TileCorner = ZeroRadius.Medium
    val BadgeCorner = ZeroRadius.Small
    val MinTouch = 48.dp
    val PlayingCorner = ZeroRadius.Large
    val PillPadding = 4.dp
    val PillHeight = MinTouch + PillPadding * 2
    val ProgressHeight = 4.dp

    fun artworkCorner(size: Dp): Dp = if (size < 64.dp) ZeroRadius.Medium else ZeroRadius.Large
}

/** ZERO widget frame: obsidian/ivory surface wrapped in a 1 dp hairline border. */
@Composable
internal fun WidgetSurface(
    palette: WidgetPalette,
    context: Context,
    padding: Dp,
    modifier: GlanceModifier = GlanceModifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(palette.border)
                .cornerRadius(WidgetDimens.Corner)
                .padding(1.dp),
    ) {
        Box(
            modifier =
                GlanceModifier
                    .fillMaxSize()
                    .background(palette.surface)
                    .cornerRadius(WidgetDimens.InnerCorner)
                    .padding(padding)
                    .clickable(openArchiveTuneAction(context)),
        ) {
            content()
        }
    }
}

/**
 * Compact ZERO audio quality badge matching `ZeroQualityBadge`:
 * Hi-Res 24-bit uses ZERO gold; 16-bit lossless uses elevated graphite; lossy stays quiet.
 */
@Composable
internal fun WidgetQualityBadge(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    modifier: GlanceModifier = GlanceModifier,
) {
    val label = state.qualityLabel?.takeIf { state.isAvailable && it.isNotBlank() } ?: return
    val background: ColorProvider
    val content: ColorProvider
    when (state.qualityTier) {
        QualityTier.HIGH_RES -> {
            background = palette.goldTint
            content = palette.goldStrong
        }
        QualityTier.LOSSLESS -> {
            background = palette.primaryContainer
            content = palette.onSurface
        }
        QualityTier.LOSSY, null -> {
            background = palette.secondaryContainer
            content = palette.onSurfaceVariant
        }
    }
    Box(
        modifier =
            modifier
                .background(background)
                .cornerRadius(WidgetDimens.BadgeCorner)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style =
                TextStyle(
                    color = content,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                ),
            maxLines = 1,
        )
    }
}

/**
 * Main action matching Player & Car Mode:
 * Playing: warm cream rounded square with obsidian pause icon (gold stays reserved for progress & Hi-Res).
 * Paused: elevated graphite circle with warm cream play icon.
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
        backgroundColor = if (state.isPlaying) palette.playActiveContainer else palette.primaryContainer,
        contentColor = if (state.isPlaying) palette.onPlayActiveContainer else palette.onPrimaryContainer,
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
    filled: Boolean = false,
    cornerRadius: Dp = WidgetDimens.CardCorner,
) {
    WidgetControlButton(
        modifier = modifier,
        action = if (next) skipNextAction() else skipPreviousAction(),
        icon = if (next) R.drawable.skip_next else R.drawable.skip_previous,
        contentDescription = context.getString(if (next) R.string.next else R.string.widget_previous),
        backgroundColor = if (filled) palette.secondaryContainer else ColorProvider(Color.Transparent),
        contentColor = palette.onSurface,
        cornerRadius = cornerRadius,
    )
}

/** Previous, play or pause, and next in one ZERO graphite pill. The main action takes the remaining width. */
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

/** Sleek 4 dp ZERO progress bar: brass gold while playing, quiet muted tone while paused. */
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
    showQualityBadge: Boolean = false,
) {
    val hasBadge = showQualityBadge && state.isAvailable && !state.qualityLabel.isNullOrBlank()
    Column(
        modifier = modifier,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            text = state.title,
            style = TextStyle(color = palette.onSurface, fontSize = titleSize, fontWeight = FontWeight.Bold),
            maxLines = titleLines,
        )
        Spacer(GlanceModifier.height(3.dp))
        if (hasBadge) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetQualityBadge(state = state, palette = palette)
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = state.artist,
                    style = TextStyle(color = palette.onSurfaceVariant, fontSize = artistSize),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        } else {
            Text(
                text = state.artist,
                style = TextStyle(color = palette.onSurfaceVariant, fontSize = artistSize),
                maxLines = 1,
            )
        }
    }
}

/** Cover and names above, ZERO pill controls below and brass-gold progress at the bottom. */
@Composable
internal fun WidgetPlayerPanel(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    innerHeight: Dp,
) {
    val showProgress = state.playbackPosition > 0f && innerHeight >= 124.dp
    val controlsHeight = WidgetDimens.PillHeight + if (showProgress) 14.dp else 0.dp
    val artworkSize = (innerHeight - controlsHeight - 10.dp).coerceIn(WidgetDimens.MinTouch, 72.dp)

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
                showQualityBadge = true,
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

/** Nothing is playing. The whole widget opens the app, framed with ZERO's gold emblem. */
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
                .size(48.dp)
                .background(palette.goldTint)
                .cornerRadius(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.music_note),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.goldStrong),
            modifier = GlanceModifier.size(24.dp),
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
