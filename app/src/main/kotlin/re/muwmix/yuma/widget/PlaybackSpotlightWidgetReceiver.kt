/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import androidx.glance.appwidget.GlanceAppWidget

class PlaybackSpotlightWidgetReceiver : BasePlaybackWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlaybackSpotlightWidget()
}
