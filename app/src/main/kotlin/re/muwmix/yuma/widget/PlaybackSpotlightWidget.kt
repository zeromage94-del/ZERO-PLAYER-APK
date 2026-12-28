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
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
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
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import re.muwmix.yuma.R

class PlaybackSpotlightWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            PlaybackSpotlightContent(context)
        }
    }
}

@Composable
internal fun PlaybackSpotlightContent(context: Context) {
    val prefs = currentState<Preferences>()
    val state = prefs.toWidgetPlaybackState(context)

    ZeroWidgetTheme {
        val palette = rememberWidgetPalette(state.dominantColor)
        val size = LocalSize.current
        val minSide = if (size.width < size.height) size.width else size.height
        val compact = minSide < 142.dp
        val padding = if (compact) 4.dp else 6.dp

        WidgetSurface(
            palette = palette,
            context = context,
            padding = padding,
        ) {
            if (!state.isAvailable && !compact) {
                WidgetEmptyState(palette = palette, context = context, stacked = true)
                return@WidgetSurface
            }

            WidgetArtwork(
                artPath = state.artPath,
                context = context,
                contentDescription = context.getString(R.string.album_cover_desc),
                targetSize = minSide,
                cornerRadius = 18.dp,
                palette = palette,
                modifier = GlanceModifier.fillMaxSize(),
            )

            PlaybackSpotlightOverlay(
                state = state,
                palette = palette,
                context = context,
                compact = compact,
            )
        }
    }
}

@Composable
private fun PlaybackSpotlightOverlay(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    compact: Boolean,
) {
    Box(
        modifier = GlanceModifier.fillMaxSize().padding(6.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (compact) {
            if (state.isAvailable) {
                WidgetPlayPauseButton(
                    state = state,
                    palette = palette,
                    context = context,
                    modifier =
                        GlanceModifier
                            .padding(bottom = 2.dp)
                            .size(50.dp),
                    iconSize = 25.dp,
                )
            } else {
                Box(
                    modifier =
                        GlanceModifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .background(palette.overlaySurface)
                            .cornerRadius(WidgetDimens.CardCorner)
                            .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.title,
                        style =
                            TextStyle(
                                color = palette.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        maxLines = 1,
                    )
                }
            }
        } else {
            Column(
                modifier =
                    GlanceModifier
                        .fillMaxWidth()
                        .background(palette.overlaySurface)
                        .cornerRadius(WidgetDimens.CardCorner)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WidgetTrackText(
                        state = state,
                        palette = palette,
                        modifier = GlanceModifier.defaultWeight(),
                        titleSize = 14.sp,
                        artistSize = 11.sp,
                        showQualityBadge = true,
                    )

                    if (state.isAvailable) {
                        Spacer(GlanceModifier.width(8.dp))
                        WidgetPlayPauseButton(
                            state = state,
                            palette = palette,
                            context = context,
                            modifier = GlanceModifier.size(48.dp),
                            iconSize = 24.dp,
                        )
                    }
                }

                if (state.isAvailable && state.playbackPosition > 0f) {
                    Spacer(GlanceModifier.height(7.dp))
                    WidgetProgressBar(state = state, palette = palette)
                }
            }
        }
    }
}
