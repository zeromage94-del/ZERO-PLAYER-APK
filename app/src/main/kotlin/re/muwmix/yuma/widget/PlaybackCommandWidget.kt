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

class PlaybackCommandWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            PlaybackCommandContent(context)
        }
    }
}

@Composable
internal fun PlaybackCommandContent(context: Context) {
    val prefs = currentState<Preferences>()
    val state = prefs.toWidgetPlaybackState(context)

    ZeroWidgetTheme(state.skin) {
        val palette = rememberWidgetPalette(state.dominantColor, state.skin)
        val size = LocalSize.current
        val compact = size.width < 170.dp || size.height < 164.dp

        WidgetSurface(
            palette = palette,
            context = context,
            padding = if (compact) 10.dp else 14.dp,
        ) {
            if (compact) {
                PlaybackCommandCompact(state = state, palette = palette, context = context)
            } else {
                PlaybackCommandPanel(state = state, palette = palette, context = context)
            }
        }
    }
}

@Composable
private fun PlaybackCommandCompact(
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
            targetSize = 54.dp,
            cornerRadius = WidgetDimens.CardCorner,
            palette = palette,
            modifier = GlanceModifier.size(54.dp),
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
                modifier = GlanceModifier.size(52.dp),
                iconSize = 26.dp,
            )
        }
    }
}

@Composable
private fun PlaybackCommandPanel(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
) {
    if (!state.isAvailable) {
        WidgetEmptyState(palette = palette, context = context, stacked = true)
        return
    }
    val size = LocalSize.current
    val isTall = size.height >= 200.dp
    val hasRoomForProgress = size.height >= 176.dp
    val artworkSize = if (isTall) 78.dp else 62.dp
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
                cornerRadius = WidgetDimens.CardCorner,
                palette = palette,
                modifier = GlanceModifier.size(artworkSize),
            )

            Spacer(GlanceModifier.width(12.dp))

            WidgetTrackText(
                state = state,
                palette = palette,
                modifier = GlanceModifier.defaultWeight(),
                titleSize = 17.sp,
                artistSize = 13.sp,
                titleLines = if (isTall) 2 else 1,
                showQualityBadge = true,
            )
        }

        Spacer(GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetSkipButton(
                next = false,
                palette = palette,
                context = context,
                modifier = GlanceModifier.size(52.dp),
                filled = true,
                cornerRadius = WidgetDimens.CardCorner,
            )
            Spacer(GlanceModifier.width(8.dp))
            WidgetPlayPauseButton(
                state = state,
                palette = palette,
                context = context,
                modifier =
                    GlanceModifier
                        .defaultWeight()
                        .height(56.dp),
                iconSize = 30.dp,
            )
            Spacer(GlanceModifier.width(8.dp))
            WidgetSkipButton(
                next = true,
                palette = palette,
                context = context,
                modifier = GlanceModifier.size(52.dp),
                filled = true,
                cornerRadius = WidgetDimens.CardCorner,
            )
        }

        if (state.isAvailable && hasRoomForProgress) {
            Spacer(GlanceModifier.height(10.dp))
            WidgetProgressBar(state = state, palette = palette)
        }
    }
}
