/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import moe.rukamori.archivetune.R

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
private fun PlaybackDeckContent(context: Context) {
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

        Box(
            modifier =
                GlanceModifier
                    .fillMaxSize()
                    .background(palette.surface)
                    .cornerRadius(WidgetDimens.Corner)
                    .padding(if (size.height < 150.dp) 8.dp else 14.dp)
                    .clickable(openArchiveTuneAction(context)),
        ) {
            when {
                size.width < 170.dp || size.height < 150.dp ->
                    PlaybackDeckCompact(state = state, palette = palette, context = context)

                !state.isAvailable -> WidgetEmptyState(palette = palette, context = context, stacked = true)

                // Not large enough for the large cover above the controls.
                size.width < 260.dp || size.height < 244.dp ->
                    WidgetPlayerPanel(state = state, palette = palette, context = context, innerHeight = size.height - 28.dp)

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
            targetSize = 54.dp,
            cornerRadius = 18.dp,
            palette = palette,
            modifier = GlanceModifier.size(54.dp),
        )

        Spacer(GlanceModifier.width(12.dp))

        Column(
            modifier = GlanceModifier.defaultWeight(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = state.title,
                style =
                    TextStyle(
                        color = palette.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                maxLines = 1,
            )
            Text(
                text = state.artist,
                style =
                    TextStyle(
                        color = palette.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                maxLines = 1,
            )
        }

        if (state.isAvailable) {
            Spacer(GlanceModifier.width(10.dp))
            WidgetPlayPauseButton(
                state = state,
                palette = palette,
                context = context,
                modifier = GlanceModifier.size(50.dp),
                iconSize = 25.dp,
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
            cornerRadius = 24.dp,
            palette = palette,
            modifier =
                GlanceModifier
                    .fillMaxWidth()
                    .height(artworkHeight),
        )

        Spacer(GlanceModifier.height(12.dp))

        Text(
            text = state.title,
            style =
                TextStyle(
                    color = palette.onSurface,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                ),
            maxLines = titleLines,
        )

        Spacer(GlanceModifier.height(3.dp))

        Text(
            text = state.artist,
            style =
                TextStyle(
                    color = palette.onSurfaceVariant,
                    fontSize = 13.sp,
                ),
            maxLines = 1,
        )

        Spacer(GlanceModifier.defaultWeight())

        WidgetExpressiveControlPill(state = state, palette = palette, context = context)

        if (state.playbackPosition > 0f) {
            Spacer(GlanceModifier.height(10.dp))
            WidgetProgressBar(state = state, palette = palette)
        }
    }
}
