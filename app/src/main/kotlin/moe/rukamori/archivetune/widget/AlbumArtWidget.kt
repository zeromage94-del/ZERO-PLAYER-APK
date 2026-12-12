/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import moe.rukamori.archivetune.R

class AlbumArtWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            AlbumArtWidgetContent(context)
        }
    }
}

@Composable
private fun AlbumArtWidgetContent(context: Context) {
    val prefs = currentState<Preferences>()
    val state = prefs.toWidgetPlaybackState(context)

    GlanceTheme(
        colors =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                GlanceTheme.colors
            } else {
                ArchiveTuneWidgetColors.providers
            },
    ) {
        val palette = rememberWidgetPalette(state.dominantColor)
        val size = LocalSize.current
        val minSide = if (size.width < size.height) size.width else size.height
        val outerPadding = if (minSide < 112.dp) 4.dp else 8.dp
        val artworkCorner = if (minSide < 112.dp) 22.dp else 24.dp

        Box(
            modifier =
                GlanceModifier
                    .fillMaxSize()
                    .background(palette.surface)
                    .cornerRadius(WidgetDimens.Corner)
                    .padding(outerPadding)
                    .clickable(openArchiveTuneAction(context)),
        ) {
            if (!state.isAvailable && minSide >= 136.dp) {
                WidgetEmptyState(palette = palette, context = context, stacked = true)
                return@Box
            }

            WidgetArtwork(
                artPath = state.artPath,
                context = context,
                contentDescription = context.getString(R.string.album_cover_desc),
                targetSize = minSide,
                cornerRadius = artworkCorner,
                palette = palette,
                modifier = GlanceModifier.fillMaxSize(),
            )

            if (state.isAvailable) {
                AlbumArtControls(
                    state = state,
                    palette = palette,
                    context = context,
                    minSide = minSide,
                )
            }
        }
    }
}

@Composable
private fun AlbumArtControls(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    minSide: Dp,
) {
    val showFullControls = minSide >= 188.dp
    Box(
        modifier = GlanceModifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (showFullControls) {
            Row(
                modifier =
                    GlanceModifier
                        .padding(bottom = 8.dp)
                        .background(palette.secondaryContainer)
                        .cornerRadius(25.dp)
                        .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetSkipButton(
                    next = false,
                    palette = palette,
                    context = context,
                    modifier = GlanceModifier.size(WidgetDimens.MinTouch),
                    filled = false,
                )
                Spacer(GlanceModifier.width(2.dp))
                WidgetPlayPauseButton(
                    state = state,
                    palette = palette,
                    context = context,
                    modifier = GlanceModifier.size(56.dp),
                    iconSize = 28.dp,
                )
                Spacer(GlanceModifier.width(2.dp))
                WidgetSkipButton(
                    next = true,
                    palette = palette,
                    context = context,
                    modifier = GlanceModifier.size(WidgetDimens.MinTouch),
                    filled = false,
                )
            }
        } else {
            WidgetPlayPauseButton(
                state = state,
                palette = palette,
                context = context,
                modifier = GlanceModifier
                        .padding(bottom = 8.dp)
                        .size(52.dp),
                iconSize = 26.dp,
            )
        }
    }
}
