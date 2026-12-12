/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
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
import moe.rukamori.archivetune.R

class MusicWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            MusicWidgetContent(context)
        }
    }
}

@Composable
private fun MusicWidgetContent(context: Context) {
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
        when (size.toMusicWidgetLayout()) {
            MusicWidgetLayout.Compact -> {
                MusicWidgetBar(
                    state = state,
                    palette = palette,
                    context = context,
                    showFullControls = false,
                    showProgress = false,
                )
            }

            MusicWidgetLayout.Bar -> {
                MusicWidgetBar(
                    state = state,
                    palette = palette,
                    context = context,
                    showFullControls = true,
                    showProgress = state.isAvailable && state.playbackPosition > 0f && size.height >= 78.dp,
                )
            }

            MusicWidgetLayout.Panel -> {
                MusicWidgetPanel(
                    state = state,
                    palette = palette,
                    context = context,
                )
            }
        }
    }
}

@Composable
private fun MusicWidgetBar(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    showFullControls: Boolean,
    showProgress: Boolean,
) {
    Box(
        modifier =
            GlanceModifier
                .fillMaxSize()
                .background(palette.surface)
                .cornerRadius(WidgetDimens.Corner)
                .padding(6.dp)
                .clickable(openArchiveTuneAction(context)),
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    GlanceModifier
                        .fillMaxWidth()
                        .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetArtwork(
                    artPath = state.artPath,
                    context = context,
                    contentDescription = context.getString(R.string.album_cover_desc),
                    targetSize = 48.dp,
                    cornerRadius = 16.dp,
                    palette = palette,
                    modifier = GlanceModifier.size(48.dp),
                )

                Spacer(GlanceModifier.width(10.dp))

                WidgetTrackText(
                    state = state,
                    palette = palette,
                    modifier = GlanceModifier.defaultWeight(),
                    titleSize = 14.sp,
                )

                if (state.isAvailable) {
                    Spacer(GlanceModifier.width(8.dp))
                    MusicWidgetControls(
                        state = state,
                        palette = palette,
                        context = context,
                        showPreviousNext = showFullControls,
                        modifier = GlanceModifier,
                        buttonModifier = GlanceModifier.size(48.dp),
                    )
                }
            }

            if (showProgress) {
                Spacer(GlanceModifier.height(6.dp))
                WidgetProgressBar(state = state, palette = palette)
            }
        }
    }
}

@Composable
private fun MusicWidgetPanel(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
) {
    val height = LocalSize.current.height
    Box(
        modifier =
            GlanceModifier
                .fillMaxSize()
                .background(palette.surface)
                .cornerRadius(WidgetDimens.Corner)
                .padding(PanelPadding)
                .clickable(openArchiveTuneAction(context)),
    ) {
        if (state.isAvailable) {
            WidgetPlayerPanel(state = state, palette = palette, context = context, innerHeight = height - PanelPadding * 2)
        } else {
            WidgetEmptyState(palette = palette, context = context, stacked = height >= 156.dp)
        }
    }
}

@Composable
private fun MusicWidgetControls(
    state: WidgetPlaybackState,
    palette: WidgetPalette,
    context: Context,
    showPreviousNext: Boolean,
    modifier: GlanceModifier,
    buttonModifier: GlanceModifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPreviousNext) {
            WidgetSkipButton(
                next = false,
                palette = palette,
                context = context,
                modifier = buttonModifier,
            )
            Spacer(GlanceModifier.width(6.dp))
        }

        WidgetPlayPauseButton(
            state = state,
            palette = palette,
            context = context,
            modifier = buttonModifier,
            iconSize = 24.dp,
        )

        if (showPreviousNext) {
            Spacer(GlanceModifier.width(6.dp))
            WidgetSkipButton(
                next = true,
                palette = palette,
                context = context,
                modifier = buttonModifier,
            )
        }
    }
}

private val PanelPadding = 16.dp

private enum class MusicWidgetLayout {
    Compact,
    Bar,
    Panel,
}

private fun DpSize.toMusicWidgetLayout(): MusicWidgetLayout =
    when {
        height >= 144.dp -> MusicWidgetLayout.Panel
        width < 300.dp -> MusicWidgetLayout.Compact
        else -> MusicWidgetLayout.Bar
    }
