/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import androidx.glance.material3.ColorProviders
import androidx.glance.unit.ColorProvider
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.quality.QualityTier
import re.muwmix.yuma.ui.theme.ZeroPalette
import java.io.File
import re.muwmix.yuma.ui.theme.ZeroSkin

@Immutable
internal data class WidgetPlaybackState(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val artPath: String?,
    val isAvailable: Boolean,
    val dominantColor: Int?,
    val playbackPosition: Float,
    val qualityLabel: String? = null,
    val qualityTier: QualityTier? = null,
    val skin: ZeroSkin = ZeroSkin.ZERO,
)

@Immutable
internal data class WidgetPalette(
    val surface: ColorProvider,
    val border: ColorProvider,
    val onSurface: ColorProvider,
    val onSurfaceVariant: ColorProvider,
    /** Warm cream active fill while playing (mirrors Player & Car Mode so gold stays on progress & Hi-Res). */
    val playActiveContainer: ColorProvider,
    val onPlayActiveContainer: ColorProvider,
    val primaryContainer: ColorProvider,
    val onPrimaryContainer: ColorProvider,
    /** ZERO brass gold accent for active progress bar and hero metrics. */
    val accent: ColorProvider,
    val onAccent: ColorProvider,
    val goldTint: ColorProvider,
    val goldStrong: ColorProvider,
    val secondaryContainer: ColorProvider,
    val onSecondaryContainer: ColorProvider,
    /** High-contrast dark obsidian dock for floating overlays over album art. */
    val overlaySurface: ColorProvider,
    val progress: ColorProvider,
    val progressTrack: ColorProvider,
    val artworkFallback: ColorProvider,
)

internal fun Preferences.toWidgetPlaybackState(context: Context): WidgetPlaybackState {
    val isAvailable = this[MusicWidgetKeys.IS_AVAILABLE] ?: false
    val rawTitle = this[MusicWidgetKeys.TRACK_TITLE].orEmpty()
    val rawArtist = this[MusicWidgetKeys.TRACK_ARTIST].orEmpty()
    val qualityTier =
        this[MusicWidgetKeys.QUALITY_TIER]
            ?.let { raw -> runCatching { QualityTier.valueOf(raw) }.getOrNull() }

    return WidgetPlaybackState(
        title =
            rawTitle.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.no_track_playing),
        artist =
            when {
                !isAvailable -> context.getString(R.string.widget_tap_to_open)
                rawArtist.isNotBlank() -> rawArtist
                else -> context.getString(R.string.unknown_artist)
            },
        isPlaying = this[MusicWidgetKeys.IS_PLAYING] ?: false,
        artPath = this[MusicWidgetKeys.ART_PATH],
        isAvailable = isAvailable,
        dominantColor = this[MusicWidgetKeys.DOMINANT_COLOR],
        playbackPosition = (this[MusicWidgetKeys.PLAYBACK_POSITION] ?: 0f).coerceIn(0f, 1f),
        qualityLabel = this[MusicWidgetKeys.QUALITY_LABEL]?.takeIf { isAvailable && it.isNotBlank() },
        qualityTier = if (isAvailable) qualityTier else null,
        skin = ZeroSkin.fromPreference(this[MusicWidgetKeys.THEME].orEmpty()) ?: ZeroSkin.ZERO,
    )
}

/** Shared ZERO theme wrapper for every home-screen widget (replaces legacy red ArchiveTune fallback). */
@Composable
internal fun ZeroWidgetTheme(
    skin: ZeroSkin,
    content: @Composable () -> Unit,
) {
    GlanceTheme(colors = ZeroWidgetColors.providersFor(skin), content = content)
}

@Composable
internal fun rememberWidgetPalette(
    dominantColor: Int?,
    skin: ZeroSkin,
): WidgetPalette {
    if (dominantColor == null) {
        return WidgetPalette(
            surface = GlanceTheme.colors.surface,
            border = GlanceTheme.colors.outline,
            onSurface = GlanceTheme.colors.onSurface,
            onSurfaceVariant = GlanceTheme.colors.onSurfaceVariant,
            playActiveContainer = GlanceTheme.colors.onSurface,
            onPlayActiveContainer = GlanceTheme.colors.surface,
            accent = GlanceTheme.colors.primary,
            onAccent = GlanceTheme.colors.onPrimary,
            goldTint = GlanceTheme.colors.tertiaryContainer,
            goldStrong = GlanceTheme.colors.onTertiaryContainer,
            primaryContainer = GlanceTheme.colors.primaryContainer,
            onPrimaryContainer = GlanceTheme.colors.onPrimaryContainer,
            secondaryContainer = GlanceTheme.colors.secondaryContainer,
            onSecondaryContainer = GlanceTheme.colors.onSecondaryContainer,
            overlaySurface = ZeroWidgetColors.idleOverlaySurfaceFor(skin),
            progress = GlanceTheme.colors.primary,
            progressTrack = GlanceTheme.colors.surfaceVariant,
            artworkFallback = GlanceTheme.colors.surfaceVariant,
        )
    }

    return remember(dominantColor, skin) {
        val dominant = Color(dominantColor)
        val nightTheme = skin.widgetPalette(dominant)
        val nightColors = widgetColorsFrom(dominant, nightTheme)
        if (skin.isDarkOnly) {
            WidgetPalette(
                surface = ColorProvider(nightColors.surface),
                border = ColorProvider(nightColors.border),
                onSurface = ColorProvider(nightColors.onSurface),
                onSurfaceVariant = ColorProvider(nightColors.onSurfaceVariant),
                playActiveContainer = ColorProvider(nightColors.onSurface),
                onPlayActiveContainer = ColorProvider(nightColors.surface),
                accent = ColorProvider(nightColors.accent),
                onAccent = ColorProvider(nightTheme.onGold),
                goldTint = ColorProvider(nightTheme.goldTint),
                goldStrong = ColorProvider(nightTheme.goldStrong),
                primaryContainer = ColorProvider(nightColors.strongContainer),
                onPrimaryContainer = ColorProvider(nightColors.onSurface),
                secondaryContainer = ColorProvider(nightColors.container),
                onSecondaryContainer = ColorProvider(nightColors.onSurface),
                overlaySurface = ColorProvider(nightColors.overlaySurface),
                progress = ColorProvider(nightColors.accent),
                progressTrack = ColorProvider(nightColors.track),
                artworkFallback = ColorProvider(nightColors.container),
            )
        } else {
            val dayTheme = ZeroPalette.Light
            val dayColors = widgetColorsFrom(dominant, dayTheme)
            WidgetPalette(
                surface = DayNightColorProvider(day = dayColors.surface, night = nightColors.surface),
                border = DayNightColorProvider(day = dayColors.border, night = nightColors.border),
                onSurface = DayNightColorProvider(day = dayColors.onSurface, night = nightColors.onSurface),
                onSurfaceVariant = DayNightColorProvider(day = dayColors.onSurfaceVariant, night = nightColors.onSurfaceVariant),
                playActiveContainer = DayNightColorProvider(day = dayColors.onSurface, night = nightColors.onSurface),
                onPlayActiveContainer = DayNightColorProvider(day = dayColors.surface, night = nightColors.surface),
                accent = DayNightColorProvider(day = dayColors.accent, night = nightColors.accent),
                onAccent = DayNightColorProvider(day = dayTheme.onGold, night = nightTheme.onGold),
                goldTint = DayNightColorProvider(day = dayTheme.goldTint, night = nightTheme.goldTint),
                goldStrong = DayNightColorProvider(day = dayTheme.goldStrong, night = nightTheme.goldStrong),
                primaryContainer = DayNightColorProvider(day = dayColors.strongContainer, night = nightColors.strongContainer),
                onPrimaryContainer = DayNightColorProvider(day = dayColors.onSurface, night = nightColors.onSurface),
                secondaryContainer = DayNightColorProvider(day = dayColors.container, night = nightColors.container),
                onSecondaryContainer = DayNightColorProvider(day = dayColors.onSurface, night = nightColors.onSurface),
                overlaySurface = DayNightColorProvider(day = dayColors.overlaySurface, night = nightColors.overlaySurface),
                progress = DayNightColorProvider(day = dayColors.accent, night = nightColors.accent),
                progressTrack = DayNightColorProvider(day = dayColors.track, night = nightColors.track),
                artworkFallback = DayNightColorProvider(day = dayColors.container, night = nightColors.container),
            )
        }
    }
}

@Composable
internal fun WidgetArtwork(
    artPath: String?,
    context: Context,
    contentDescription: String,
    targetSize: Dp,
    cornerRadius: Dp,
    palette: WidgetPalette,
    modifier: GlanceModifier = GlanceModifier,
    fallbackIconSize: Dp = targetSize * 0.48f,
) {
    val bitmap =
        remember(artPath, targetSize) {
            artPath?.let { WidgetArtworkCache.decode(it, context, targetSize) }
        }

    Box(modifier = modifier) {
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier =
                    GlanceModifier
                        .fillMaxSize()
                        .cornerRadius(cornerRadius),
            )
        } else {
            Box(
                modifier =
                    GlanceModifier
                        .fillMaxSize()
                        .cornerRadius(cornerRadius)
                        .background(palette.artworkFallback),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.music_note),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(palette.onSurfaceVariant),
                    modifier = GlanceModifier.size(fallbackIconSize),
                )
            }
        }
    }
}

@Composable
internal fun WidgetControlButton(
    modifier: GlanceModifier,
    action: Action,
    @DrawableRes icon: Int,
    contentDescription: String,
    backgroundColor: ColorProvider,
    contentColor: ColorProvider,
    cornerRadius: Dp,
    iconSize: Dp = 24.dp,
) {
    Box(
        modifier =
            modifier
                .background(backgroundColor)
                .cornerRadius(cornerRadius)
                .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(contentColor),
            modifier = GlanceModifier.size(iconSize),
        )
    }
}

internal fun openArchiveTuneAction(context: Context): Action =
    actionStartActivity(
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
    )

internal fun playPauseAction(): Action = actionRunCallback<PlayPauseAction>()

internal fun skipNextAction(): Action = actionRunCallback<SkipNextAction>()

internal fun skipPreviousAction(): Action = actionRunCallback<SkipPrevAction>()

/** Widget palettes backed directly by the [ZeroPalette] of each theme. */
internal object ZeroWidgetColors {
    private val providers =
        ZeroSkin.entries.associateWith { skin ->
            val night = darkScheme(skin.palette)
            ColorProviders(light = if (skin.isDarkOnly) night else lightScheme(), dark = night)
        }

    fun providersFor(skin: ZeroSkin) = providers.getValue(skin)

    fun idleOverlaySurfaceFor(skin: ZeroSkin): ColorProvider {
        val night = skin.palette.surface1.copy(alpha = 0.92f)
        return DayNightColorProvider(
            day = if (skin.isDarkOnly) night else ZeroPalette.Light.base.copy(alpha = 0.92f),
            night = night,
        )
    }

    private fun lightScheme() =
        ZeroPalette.Light.run {
            lightColorScheme(
                primary = gold,
                onPrimary = onGold,
                primaryContainer = surface4,
                onPrimaryContainer = text,
                secondary = text2,
                onSecondary = base,
                secondaryContainer = surface2,
                onSecondaryContainer = text,
                tertiary = goldStrong,
                onTertiary = onGold,
                tertiaryContainer = goldTint,
                onTertiaryContainer = goldStrong,
                surface = base,
                onSurface = text,
                onSurfaceVariant = text2,
                surfaceVariant = surface3,
                outline = line,
            )
        }

    private fun darkScheme(palette: ZeroPalette) =
        palette.run {
            darkColorScheme(
                primary = gold,
                onPrimary = onGold,
                primaryContainer = surface4,
                onPrimaryContainer = text,
                secondary = text2,
                onSecondary = base,
                secondaryContainer = surface2,
                onSecondaryContainer = text,
                tertiary = goldStrong,
                onTertiary = onGold,
                tertiaryContainer = goldTint,
                onTertiaryContainer = goldStrong,
                surface = surface1,
                onSurface = text,
                onSurfaceVariant = text2,
                surfaceVariant = surface3,
                outline = line,
            )
        }
}

/** Tema que os widgets mostram: com cor dinâmica ou cor avulsa ligada, ficam no visual ZERO. */
internal fun widgetTheme(
    dynamicTheme: Boolean?,
    customThemeColor: String?,
): String {
    val skin = if (dynamicTheme == true) null else ZeroSkin.fromPreference(customThemeColor.orEmpty())
    return (skin ?: ZeroSkin.ZERO).preferenceValue
}

/** No Eclipse o destaque é a cor da capa, como no app. Nos outros temas ele é fixo. */
internal fun ZeroSkin.widgetPalette(dominant: Color): ZeroPalette =
    if (this == ZeroSkin.ECLIPSE) palette.withAccent(dominant) else palette

private object WidgetArtworkCache {
    private const val CacheSizeBytes = 4 * 1024 * 1024

    private val cache =
        object : LruCache<String, Bitmap>(CacheSizeBytes) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = value.byteCount
        }

    fun decode(
        path: String,
        context: Context,
        targetSize: Dp,
    ): Bitmap? {
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return null

        val targetPx =
            (targetSize.value * context.resources.displayMetrics.density)
                .toInt()
                .coerceAtLeast(64)
        val cacheKey = "${file.absolutePath}:${file.lastModified()}:$targetPx"
        cache.get(cacheKey)?.let { return it }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options =
            BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds, targetPx, targetPx)
            }
        return BitmapFactory.decodeFile(file.absolutePath, options)?.also {
            cache.put(cacheKey, it)
        }
    }
}

private fun calculateInSampleSize(
    options: BitmapFactory.Options,
    requestedWidth: Int,
    requestedHeight: Int,
): Int {
    var sampleSize = 1
    val width = options.outWidth
    val height = options.outHeight

    if (height > requestedHeight || width > requestedWidth) {
        val halfHeight = height / 2
        val halfWidth = width / 2
        while (halfHeight / sampleSize >= requestedHeight && halfWidth / sampleSize >= requestedWidth) {
            sampleSize *= 2
        }
    }

    return sampleSize.coerceAtLeast(1)
}

/**
 * ZERO dark-obsidian widget colors subtly tinted by the album cover.
 * Mirrors PlayerColors: always deep graphite with warm cream text and ZERO brass gold accent,
 * guaranteeing WCAG AAA/AA contrast for every cover color.
 */
internal data class WidgetColors(
    val surface: Color,
    val border: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val accent: Color,
    val container: Color,
    val strongContainer: Color,
    val overlaySurface: Color,
    val track: Color,
)

internal fun widgetColorsFrom(
    dominant: Color,
    palette: ZeroPalette = ZeroPalette.Dark,
): WidgetColors {
    val onSurface = palette.text
    val surface =
        palette.surface1
            .blendWith(dominant, COVER_TINT_FRACTION)
            .blendedUntil(palette.base) {
                contrastRatio(it, onSurface) >= MIN_TEXT_SURFACE_CONTRAST &&
                    contrastRatio(it, palette.gold) >= MIN_ACCENT_SURFACE_CONTRAST
            }
    val container =
        surface
            .blendWith(palette.surface3, 0.62f)
            .blendedUntil(palette.surface1) { contrastRatio(it, onSurface) >= MIN_CONTAINER_TEXT_CONTRAST }
    val strongContainer =
        surface
            .blendWith(palette.surface4, 0.75f)
            .blendedUntil(palette.surface2) { contrastRatio(it, onSurface) >= MIN_STRONG_CONTAINER_CONTRAST }
    return WidgetColors(
        surface = surface,
        border = surface.blendWith(palette.line, 0.78f),
        onSurface = onSurface,
        onSurfaceVariant = palette.text2,
        accent = palette.gold,
        container = container,
        strongContainer = strongContainer,
        overlaySurface = surface.copy(alpha = 0.92f),
        track = surface.blendWith(palette.text, 0.16f),
    )
}

private const val COVER_TINT_FRACTION = 0.16f
private const val MIN_TEXT_SURFACE_CONTRAST = 10f
private const val MIN_ACCENT_SURFACE_CONTRAST = 4.5f
private const val MIN_CONTAINER_TEXT_CONTRAST = 8f
private const val MIN_STRONG_CONTAINER_CONTRAST = 6f
private const val BLEND_STEP = 0.08f

private inline fun Color.blendedUntil(
    target: Color,
    enough: (Color) -> Boolean,
): Color {
    var color = this
    var fraction = 0f
    while (!enough(color) && fraction < 1f) {
        fraction += BLEND_STEP
        color = blendWith(target, fraction)
    }
    return color
}

/** WCAG contrast ratio of two opaque colors, from 1 to 21. */
internal fun contrastRatio(
    first: Color,
    second: Color,
): Float {
    val a = first.luminance()
    val b = second.luminance()
    return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
}

private fun Color.blendWith(
    other: Color,
    fraction: Float,
): Color {
    val clampedFraction = fraction.coerceIn(0f, 1f)
    val inverse = 1f - clampedFraction
    return Color(
        red = red * inverse + other.red * clampedFraction,
        green = green * inverse + other.green * clampedFraction,
        blue = blue * inverse + other.blue * clampedFraction,
        alpha = alpha * inverse + other.alpha * clampedFraction,
    )
}
