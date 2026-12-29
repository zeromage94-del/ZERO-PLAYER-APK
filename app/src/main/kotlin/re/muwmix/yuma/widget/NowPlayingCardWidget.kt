/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import re.muwmix.yuma.R

/**
 * Now Playing Card widget — landscape ZERO 4x2 card with full-height artwork,
 * bold title, audio quality badge, unified graphite control pill, and brass-gold progress bar.
 */
class NowPlayingCardWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            NowPlayingCardContent(context)
        }
    }
}

@Composable
internal fun NowPlayingCardContent(context: Context) {
    val prefs = currentState<Preferences>()
    val state = prefs.toWidgetPlaybackState(context)

    ZeroWidgetTheme(state.skin) {
        val palette = rememberWidgetPalette(state.dominantColor, state.skin)
        val size = LocalSize.current

        WidgetSurface(
            palette = palette,
            context = context,
            padding = 12.dp,
        ) {
            if (size.height < 132.dp) {
                NowPlayingCardBar(state = state, palette = palette, context = context)
            } else {
                NowPlayingCardPanel(
                    state = state,
                    palette = palette,
                    context = context,
                    size = size,
                )
            }
        }
    }
}

@Composable
private fun NowPlayingCardBar(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
) {
    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetArtwork(
            artPath = state.artPath,
            context = context,
            contentDescription = context.getString(R.string.album_cover_desc),
            targetSize = 48.dp,
            cornerRadius = WidgetDimens.TileCorner,
            palette = palette,
            modifier = GlanceModifier.size(48.dp),
        )

        Spacer(GlanceModifier.width(10.dp))

        WidgetTrackText(
            state = state,
            palette = palette,
            modifier = GlanceModifier.defaultWeight(),
            titleSize = 14.sp,
            artistSize = 12.sp,
            showQualityBadge = true,
        )

        if (state.isAvailable) {
            Spacer(GlanceModifier.width(8.dp))
            WidgetPlayPauseButton(
                state = state,
                palette = palette,
                context = context,
                modifier = GlanceModifier.size(WidgetDimens.MinTouch),
                iconSize = 22.dp,
            )
        }
    }
}

@Composable
private fun NowPlayingCardPanel(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    size: DpSize,
) {
    if (!state.isAvailable) {
        WidgetEmptyState(palette = palette, context = context, stacked = false)
        return
    }
    val artworkSize = minOf(size.height - 26.dp, size.width - 190.dp).coerceIn(56.dp, 160.dp)

    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetArtwork(
            artPath = state.artPath,
            context = context,
            contentDescription = context.getString(R.string.album_cover_desc),
            targetSize = artworkSize,
            cornerRadius = WidgetDimens.CardCorner,
            palette = palette,
            modifier = GlanceModifier.size(artworkSize),
        )

        Spacer(GlanceModifier.width(14.dp))

        Column(
            modifier =
                GlanceModifier
                    .defaultWeight()
                    .fillMaxHeight(),
        ) {
            WidgetTrackText(
                state = state,
                palette = palette,
                titleSize = 17.sp,
                artistSize = 13.sp,
                titleLines = if (size.height >= 164.dp) 2 else 1,
                showQualityBadge = true,
            )

            Spacer(GlanceModifier.defaultWeight())

            WidgetExpressiveControlPill(state = state, palette = palette, context = context)

            if (state.isAvailable && size.height >= 146.dp) {
                Spacer(GlanceModifier.height(8.dp))
                WidgetProgressBar(state = state, palette = palette)
            }
        }
    }
}
