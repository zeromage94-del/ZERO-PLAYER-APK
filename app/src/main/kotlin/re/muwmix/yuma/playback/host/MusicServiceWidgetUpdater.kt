/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.host

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.PowerManager
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.media3.common.Player
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.extensions.SilentHandler
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.ui.component.quality.audioQualityOf
import re.muwmix.yuma.utils.reportException
import re.muwmix.yuma.widget.AlbumArtWidget
import re.muwmix.yuma.widget.ListeningInsightsWidget
import re.muwmix.yuma.widget.LoadWidgetInsightsUseCase
import re.muwmix.yuma.widget.MusicWidget
import re.muwmix.yuma.widget.MusicWidgetKeys
import re.muwmix.yuma.widget.NowPlayingCardWidget
import re.muwmix.yuma.widget.PlaybackCapsuleWidget
import re.muwmix.yuma.widget.PlaybackCommandWidget
import re.muwmix.yuma.widget.PlaybackDeckWidget
import re.muwmix.yuma.widget.PlaybackSpotlightWidget
import re.muwmix.yuma.widget.WidgetInsightsSnapshot
import re.muwmix.yuma.widget.toWidgetPreferenceValue

internal class MusicServiceWidgetUpdater(
    private val service: MusicService,
    private val player: Player,
    private val scope: CoroutineScope,
    private val loadWidgetInsights: LoadWidgetInsightsUseCase,
) {
    private val updates = WidgetUpdateQueue(scope) { pushState() }
    private val covers = WidgetCoverCache { uri -> loadCover(Uri.parse(uri)) }
    private val lastPushed = HashMap<Class<out GlanceAppWidget>, Pair<List<GlanceId>, WidgetSnapshot>>()
    private var shownProgress = 0f
    private var progressJob: Job? = null

    /** To be called when something the widgets show has changed: song, play or pause, seek, cover. */
    fun update() = updates.request()

    fun updateProgressTracking() {
        progressJob?.cancel()
        progressJob = null
        if (!player.isPlaying || player.duration <= 0) return
        progressJob =
            scope.launch(SilentHandler) {
                while (isActive && player.isPlaying) {
                    delay(WIDGET_PROGRESS_INTERVAL_MS)
                    val progress = player.playbackProgress()
                    val worthIt =
                        !CarMode.isOpen.value &&
                            shouldPushWidgetProgress(
                                installed = hasProgressWidget(),
                                interactive = isScreenOn(),
                                shown = shownProgress,
                                current = progress,
                            )
                    // Outside this job: a pause cancels it, and must not stop an update half way.
                    if (worthIt) scope.launch(SilentHandler) { updates.exclusive { updateProgress(progress) } }
                }
            }
    }

    private fun isScreenOn(): Boolean = service.getSystemService(PowerManager::class.java)?.isInteractive != false

    private suspend fun hasProgressWidget(): Boolean {
        val manager = GlanceAppWidgetManager(service)
        return playbackWidgets.any { it.showsProgress && manager.getGlanceIds(it.widgetClass).isNotEmpty() }
    }

    private suspend fun pushState() {
        val manager = GlanceAppWidgetManager(service)
        val installed =
            playbackWidgets.mapNotNull { target ->
                manager.getGlanceIds(target.widgetClass).takeIf { it.isNotEmpty() }?.let { target to it }
            }
        lastPushed.keys.retainAll(installed.mapTo(HashSet()) { (target, _) -> target.widgetClass })
        if (installed.isEmpty()) return

        val mediaItem = player.currentMediaItem
        val meta = mediaItem?.mediaMetadata
        val cover = meta?.artworkUri?.let { coverSoon(it.toString()) }
        val quality = if (mediaItem != null) audioQualityOf(service.audioSignalPath.value.source) else null
        val snapshot =
            WidgetSnapshot(
                title = meta?.title?.toString() ?: service.getString(R.string.no_track_playing),
                artist = meta?.artist?.toString().orEmpty(),
                isPlaying = player.isPlaying,
                isAvailable = mediaItem != null,
                playbackPosition = player.playbackProgress(),
                artPath = cover?.file?.absolutePath,
                dominantColor = cover?.dominantColor,
                qualityLabel = quality?.shortLabel,
                qualityTier = quality?.tier?.name,
                insights = WidgetInsightsSnapshot.Empty,
            )
        shownProgress = snapshot.playbackPosition

        installed.forEach { (target, ids) ->
            val previous = lastPushed[target.widgetClass]
            if (previous != null && previous.first == ids && previous.second.looksLike(snapshot, target.showsProgress)) return@forEach
            updateWidget(target, ids, snapshot)
            lastPushed[target.widgetClass] = ids to snapshot
        }
    }

    private suspend fun updateProgress(progress: Float) {
        shownProgress = progress
        val manager = GlanceAppWidgetManager(service)
        playbackWidgets.filter { it.showsProgress }.forEach { target ->
            manager.getGlanceIds(target.widgetClass).forEach { id ->
                updateAppWidgetState(service, PreferencesGlanceStateDefinition, id) { prefs ->
                    prefs.toMutableWidgetPreferences().apply {
                        this[MusicWidgetKeys.PLAYBACK_POSITION] = progress
                    }
                }
                target.widget.update(service, id)
            }
            lastPushed.computeIfPresent(target.widgetClass) { _, (ids, shown) -> ids to shown.copy(playbackPosition = progress) }
        }
    }

    private suspend fun updateWidget(
        target: WidgetTarget,
        ids: List<GlanceId>,
        snapshot: WidgetSnapshot,
    ) {
        val targetSnapshot =
            if (target.requiresInsights) {
                snapshot.copy(insights = loadInsightsSnapshot())
            } else {
                snapshot
            }

        ids.forEach { id ->
            updateAppWidgetState(service, PreferencesGlanceStateDefinition, id) { prefs ->
                prefs.toMutableWidgetPreferences().apply {
                    writeSnapshot(targetSnapshot)
                }
            }
            target.widget.update(service, id)
        }
    }

    private fun Preferences.toMutableWidgetPreferences(): MutablePreferences =
        mutablePreferencesOf().also { mutable ->
            this[MusicWidgetKeys.TRACK_TITLE]?.let { mutable[MusicWidgetKeys.TRACK_TITLE] = it }
            this[MusicWidgetKeys.TRACK_ARTIST]?.let { mutable[MusicWidgetKeys.TRACK_ARTIST] = it }
            this[MusicWidgetKeys.ART_PATH]?.let { mutable[MusicWidgetKeys.ART_PATH] = it }
            this[MusicWidgetKeys.IS_PLAYING]?.let { mutable[MusicWidgetKeys.IS_PLAYING] = it }
            this[MusicWidgetKeys.IS_AVAILABLE]?.let { mutable[MusicWidgetKeys.IS_AVAILABLE] = it }
            this[MusicWidgetKeys.DOMINANT_COLOR]?.let { mutable[MusicWidgetKeys.DOMINANT_COLOR] = it }
            this[MusicWidgetKeys.PLAYBACK_POSITION]?.let { mutable[MusicWidgetKeys.PLAYBACK_POSITION] = it }
            this[MusicWidgetKeys.QUALITY_LABEL]?.let { mutable[MusicWidgetKeys.QUALITY_LABEL] = it }
            this[MusicWidgetKeys.QUALITY_TIER]?.let { mutable[MusicWidgetKeys.QUALITY_TIER] = it }
            this[MusicWidgetKeys.LISTENING_TIME]?.let { mutable[MusicWidgetKeys.LISTENING_TIME] = it }
            this[MusicWidgetKeys.TOTAL_PLAYS]?.let { mutable[MusicWidgetKeys.TOTAL_PLAYS] = it }
            this[MusicWidgetKeys.RECENT_SONGS]?.let { mutable[MusicWidgetKeys.RECENT_SONGS] = it }
            this[MusicWidgetKeys.GENRES]?.let { mutable[MusicWidgetKeys.GENRES] = it }
            this[MusicWidgetKeys.RECOMMENDATIONS]?.let { mutable[MusicWidgetKeys.RECOMMENDATIONS] = it }
            this[MusicWidgetKeys.TOP_SONG_SUMMARY]?.let { mutable[MusicWidgetKeys.TOP_SONG_SUMMARY] = it }
        }

    private fun MutablePreferences.writeSnapshot(snapshot: WidgetSnapshot) {
        this[MusicWidgetKeys.TRACK_TITLE] = snapshot.title
        this[MusicWidgetKeys.TRACK_ARTIST] = snapshot.artist
        this[MusicWidgetKeys.IS_PLAYING] = snapshot.isPlaying
        this[MusicWidgetKeys.IS_AVAILABLE] = snapshot.isAvailable
        this[MusicWidgetKeys.PLAYBACK_POSITION] = snapshot.playbackPosition

        val artPath = snapshot.artPath
        if (artPath != null) {
            this[MusicWidgetKeys.ART_PATH] = artPath
        } else {
            remove(MusicWidgetKeys.ART_PATH)
        }

        val dominantColor = snapshot.dominantColor
        if (dominantColor != null) {
            this[MusicWidgetKeys.DOMINANT_COLOR] = dominantColor
        } else {
            remove(MusicWidgetKeys.DOMINANT_COLOR)
        }

        val qualityLabel = snapshot.qualityLabel
        if (!qualityLabel.isNullOrBlank()) {
            this[MusicWidgetKeys.QUALITY_LABEL] = qualityLabel
        } else {
            remove(MusicWidgetKeys.QUALITY_LABEL)
        }

        val qualityTier = snapshot.qualityTier
        if (!qualityTier.isNullOrBlank()) {
            this[MusicWidgetKeys.QUALITY_TIER] = qualityTier
        } else {
            remove(MusicWidgetKeys.QUALITY_TIER)
        }

        writeInsights(snapshot.insights)
    }

    private fun MutablePreferences.writeInsights(insights: WidgetInsightsSnapshot) {
        if (insights.listeningTime.isNotBlank()) {
            this[MusicWidgetKeys.LISTENING_TIME] = insights.listeningTime
        } else {
            remove(MusicWidgetKeys.LISTENING_TIME)
        }
        if (insights.totalPlays.isNotBlank()) {
            this[MusicWidgetKeys.TOTAL_PLAYS] = insights.totalPlays
        } else {
            remove(MusicWidgetKeys.TOTAL_PLAYS)
        }
        writeList(MusicWidgetKeys.RECENT_SONGS, insights.recentSongs)
        writeList(MusicWidgetKeys.GENRES, insights.genres)
        writeList(MusicWidgetKeys.RECOMMENDATIONS, insights.recommendations)

        val topSongSummary = insights.topSongSummary
        if (!topSongSummary.isNullOrBlank()) {
            this[MusicWidgetKeys.TOP_SONG_SUMMARY] = topSongSummary
        } else {
            remove(MusicWidgetKeys.TOP_SONG_SUMMARY)
        }
    }

    private fun MutablePreferences.writeList(
        key: Preferences.Key<String>,
        values: List<String>,
    ) {
        if (values.isEmpty()) {
            remove(key)
        } else {
            this[key] = values.toWidgetPreferenceValue()
        }
    }

    private suspend fun loadInsightsSnapshot(): WidgetInsightsSnapshot =
        try {
            loadWidgetInsights()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            reportException(error)
            WidgetInsightsSnapshot.Empty
        }

    /** A slow network must not keep the old song on the widget: the names go first and the cover comes later. */
    private suspend fun coverSoon(uri: String): WidgetCover? {
        var finished = false
        val cover = withTimeoutOrNull(COVER_TIMEOUT_MS) { covers.get(uri).also { finished = true } }
        if (!finished) scope.launch(SilentHandler) { if (covers.get(uri) != null) updates.request() }
        return cover
    }

    private suspend fun loadCover(uri: Uri): WidgetCover? {
        val file = cacheAlbumArt(uri) ?: return null
        return WidgetCover(file, extractDominantColor(file))
    }

    private suspend fun cacheAlbumArt(uri: Uri): File? =
        withContext(Dispatchers.IO) {
            val dest = File(service.cacheDir, "widget_art_${Integer.toHexString(uri.toString().hashCode())}.jpg")
            try {
                when (uri.scheme) {
                    // The content behind a local address can change.
                    "content", "file" ->
                        service.contentResolver.openInputStream(uri)?.use { src -> dest.replaceWith { src.copyTo(it) } }

                    "https", "http" ->
                        if (dest.length() == 0L) {
                            val request =
                                ImageRequest
                                    .Builder(service.applicationContext)
                                    .data(uri.toString())
                                    .size(COVER_SIZE_PX, COVER_SIZE_PX)
                                    .allowHardware(false)
                                    .build()
                            val result = service.applicationContext.imageLoader.execute(request) as? SuccessResult
                            result?.image?.toBitmap()?.let { bitmap ->
                                dest.replaceWith { bitmap.compress(Bitmap.CompressFormat.JPEG, COVER_JPEG_QUALITY, it) }
                            }
                        }
                }
                dest.takeIf { it.length() > 0L }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        }

    /** Writes to a temporary file first, so that an interrupted write never leaves half a cover behind. */
    private fun File.replaceWith(write: (OutputStream) -> Unit) {
        val part = File(parentFile, "$name.part")
        part.outputStream().use(write)
        if (!part.renameTo(this)) part.delete()
    }

    /** The palette does not need a large image: the cover is decoded at 128 px at most and released at once. */
    private suspend fun extractDominantColor(file: File): Int? =
        withContext(Dispatchers.Default) {
            var bitmap: Bitmap? = null
            try {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, options)
                options.inSampleSize = paletteSampleSize(options.outWidth, options.outHeight)
                options.inJustDecodeBounds = false
                bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
                bitmap?.let { small ->
                    val palette = Palette.from(small).generate()
                    palette.getDarkVibrantColor(palette.getDominantColor(Color.DKGRAY))
                }
            } catch (_: Exception) {
                null
            } finally {
                bitmap?.recycle()
            }
        }

    private fun Player.playbackProgress(): Float =
        if (duration > 0) (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f

    private data class WidgetSnapshot(
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        val isAvailable: Boolean,
        val playbackPosition: Float,
        val artPath: String?,
        val dominantColor: Int?,
        val qualityLabel: String? = null,
        val qualityTier: String? = null,
        val insights: WidgetInsightsSnapshot,
    ) {
        /** Same content on the widget: only the position moved, and not enough to notice (or widget has no progress bar). */
        fun looksLike(other: WidgetSnapshot, showsProgress: Boolean = true): Boolean =
            copy(playbackPosition = other.playbackPosition) == other &&
                (!showsProgress || !isVisibleWidgetProgress(playbackPosition, other.playbackPosition))
    }

    private data class WidgetTarget(
        val widgetClass: Class<out GlanceAppWidget>,
        val widget: GlanceAppWidget,
        val showsProgress: Boolean = true,
        val requiresInsights: Boolean = false,
    )

    private companion object {
        const val COVER_SIZE_PX = 512
        const val COVER_TIMEOUT_MS = 4_000L
        const val COVER_JPEG_QUALITY = 88

        val playbackWidgets =
            listOf(
                WidgetTarget(MusicWidget::class.java, MusicWidget()),
                WidgetTarget(NowPlayingCardWidget::class.java, NowPlayingCardWidget()),
                WidgetTarget(PlaybackDeckWidget::class.java, PlaybackDeckWidget()),
                WidgetTarget(AlbumArtWidget::class.java, AlbumArtWidget(), showsProgress = false),
                WidgetTarget(PlaybackCapsuleWidget::class.java, PlaybackCapsuleWidget()),
                WidgetTarget(PlaybackSpotlightWidget::class.java, PlaybackSpotlightWidget()),
                WidgetTarget(PlaybackCommandWidget::class.java, PlaybackCommandWidget()),
                WidgetTarget(
                    widgetClass = ListeningInsightsWidget::class.java,
                    widget = ListeningInsightsWidget(),
                    showsProgress = false,
                    requiresInsights = true,
                ),
            )
    }
}
