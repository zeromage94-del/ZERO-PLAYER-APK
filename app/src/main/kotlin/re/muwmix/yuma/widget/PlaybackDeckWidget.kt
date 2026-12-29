/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import android.content.Context
import androidx.compose.runtime.Composable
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
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import re.muwmix.yuma.R

class PlaybackDeckWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            PlaybackDeckContent(context)
        }
    }
}

@Composable
internal fun PlaybackDeckContent(context: Context) {
    val prefs = currentState<Preferences>()
    val state = prefs.toWidgetPlaybackState(context)

    ZeroWidgetTheme(state.skin) {
        val palette = rememberWidgetPalette(state.dominantColor, state.skin)
        val size = LocalSize.current
        val padding = if (size.height < 150.dp) 10.dp else 14.dp

        WidgetSurface(
            palette = palette,
            context = context,
            padding = padding,
        ) {
            when {
                size.width < 170.dp || size.height < 150.dp ->
                    PlaybackDeckCompact(state = state, palette = palette, context = context)

                !state.isAvailable -> WidgetEmptyState(palette = palette, context = context, stacked = true)

                size.width < 260.dp || size.height < 244.dp ->
                    WidgetPlayerPanel(
                        state = state,
                        palette = palette,
                        context = context,
                        innerHeight = size.height - padding * 2 - 2.dp,
                    )

                else -> PlaybackDeckPanel(state = state, palette = palette, context = context)
            }
        }
    }
}

@Composable
private fun PlaybackDeckCompact(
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
            targetSize = 52.dp,
            cornerRadius = WidgetDimens.TileCorner,
            palette = palette,
            modifier = GlanceModifier.size(52.dp),
        )

        Spacer(GlanceModifier.width(12.dp))

        WidgetTrackText(
            state = state,
            palette = palette,
            modifier = GlanceModifier.defaultWeight(),
            titleSize = 15.sp,
            artistSize = 12.sp,
        )

        if (state.isAvailable) {
            Spacer(GlanceModifier.width(10.dp))
            WidgetPlayPauseButton(
                state = state,
                palette = palette,
                context = context,
                modifier = GlanceModifier.size(48.dp),
                iconSize = 24.dp,
            )
        }
    }
}

@Composable
private fun PlaybackDeckPanel(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
) {
    val size = LocalSize.current
    val titleLines = if (size.height >= 300.dp) 2 else 1
    val artworkHeight = (size.height - if (titleLines == 2) 196.dp else 172.dp).coerceIn(72.dp, 220.dp)

    Column(modifier = GlanceModifier.fillMaxSize()) {
        WidgetArtwork(
            artPath = state.artPath,
            context = context,
            contentDescription = context.getString(R.string.album_cover_desc),
            targetSize = artworkHeight,
            cornerRadius = WidgetDimens.CardCorner,
            palette = palette,
            modifier =
                GlanceModifier
                    .fillMaxWidth()
                    .height(artworkHeight),
        )

        Spacer(GlanceModifier.height(12.dp))

        WidgetTrackText(
            state = state,
            palette = palette,
            titleSize = 18.sp,
            artistSize = 13.sp,
            titleLines = titleLines,
            showQualityBadge = true,
        )

        Spacer(GlanceModifier.defaultWeight())

        WidgetExpressiveControlPill(state = state, palette = palette, context = context)

        if (state.isAvailable) {
            Spacer(GlanceModifier.height(10.dp))
            WidgetProgressBar(state = state, palette = palette)
        }
    }
}
