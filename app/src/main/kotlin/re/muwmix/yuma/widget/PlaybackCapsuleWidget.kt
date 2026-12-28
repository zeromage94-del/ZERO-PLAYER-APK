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

class PlaybackCapsuleWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            PlaybackCapsuleContent(context)
        }
    }
}

@Composable
internal fun PlaybackCapsuleContent(context: Context) {
    val prefs = currentState<Preferences>()
    val state = prefs.toWidgetPlaybackState(context)

    ZeroWidgetTheme {
        val palette = rememberWidgetPalette(state.dominantColor)
        val size = LocalSize.current
        val compact = size.width < 292.dp || size.height < 82.dp

        WidgetSurface(
            palette = palette,
            context = context,
            padding = if (compact) 8.dp else 10.dp,
        ) {
            PlaybackCapsuleLayout(
                state = state,
                palette = palette,
                context = context,
                compact = compact,
            )
        }
    }
}

@Composable
private fun PlaybackCapsuleLayout(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    compact: Boolean,
) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier =
                GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val artworkSize = if (compact) 48.dp else 56.dp
            WidgetArtwork(
                artPath = state.artPath,
                context = context,
                contentDescription = context.getString(R.string.album_cover_desc),
                targetSize = artworkSize,
                cornerRadius = if (compact) WidgetDimens.TileCorner else WidgetDimens.CardCorner,
                palette = palette,
                modifier = GlanceModifier.size(artworkSize),
            )

            Spacer(GlanceModifier.width(if (compact) 10.dp else 12.dp))

            WidgetTrackText(
                state = state,
                palette = palette,
                modifier = GlanceModifier.defaultWeight(),
                titleSize = if (compact) 14.sp else 16.sp,
                artistSize = if (compact) 12.sp else 13.sp,
                showQualityBadge = !compact,
            )

            if (state.isAvailable) {
                Spacer(GlanceModifier.width(if (compact) 8.dp else 10.dp))
                WidgetPlayPauseButton(
                    state = state,
                    palette = palette,
                    context = context,
                    modifier = GlanceModifier.size(if (compact) 48.dp else 54.dp),
                    iconSize = if (compact) 24.dp else 26.dp,
                )
            }
        }

        if (state.isAvailable && state.playbackPosition > 0f) {
            Spacer(GlanceModifier.height(6.dp))
            WidgetProgressBar(state = state, palette = palette)
        }
    }
}
