package re.muwmix.yuma.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.2: 4.5:1 for text, 3:1 for icons and control borders, on every surface where they can appear. */
class ZeroPaletteTest {
    private val palettes =
        mapOf("light" to ZeroPalette.Light) + ZeroSkin.entries.associate { it.name to it.palette }

    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val lighter = maxOf(a.luminance(), b.luminance()) + 0.05
        val darker = minOf(a.luminance(), b.luminance()) + 0.05
        return lighter / darker
    }

    private fun assertContrast(
        what: String,
        minimum: Double,
        foreground: Color,
        background: Color,
    ) {
        val ratio = contrast(foreground, background)
        assertTrue("$what: %.2f, needs $minimum".format(ratio), ratio >= minimum)
    }

    @Test
    fun `every text colour is readable on every surface`() {
        palettes.forEach { (name, palette) ->
            val texts =
                with(palette) {
                    mapOf(
                        "text" to text,
                        "text2" to text2,
                        "text3" to text3,
                        "gold" to gold,
                        "goldStrong" to goldStrong,
                        "error" to error,
                        "warning" to warning,
                        "success" to success,
                    )
                }
            texts.forEach { (role, color) ->
                palette.surfaces.forEachIndexed { level, surface -> assertContrast("$name $role on surface $level", 4.5, color, surface) }
            }
        }
    }

    @Test
    fun `control borders are visible on every surface`() {
        palettes.forEach { (name, palette) ->
            palette.surfaces.forEachIndexed { level, surface -> assertContrast("$name outline on surface $level", 3.0, palette.outline, surface) }
        }
    }

    @Test
    fun `text over a tinted fill is readable`() {
        palettes.forEach { (name, palette) ->
            assertContrast("$name onGold on gold", 4.5, palette.onGold, palette.gold)
            assertContrast("$name onGold on goldStrong", 4.5, palette.onGold, palette.goldStrong)
            assertContrast("$name goldStrong on goldTint", 4.5, palette.goldStrong, palette.goldTint)
            assertContrast("$name text on goldTint", 4.5, palette.text, palette.goldTint)
            assertContrast("$name onError on error", 4.5, palette.onError, palette.error)
            assertContrast("$name onErrorTint on errorTint", 4.5, palette.onErrorTint, palette.errorTint)
        }
    }

    @Test
    fun `every Material pair the components use is readable`() {
        val schemes =
            mapOf(
                "dark" to ZeroTheme.DarkColors,
                "light" to ZeroTheme.LightColors,
                "pure black" to ZeroTheme.DarkColors.pureBlack(true),
            ) + ZeroSkin.entries.associate { it.name to ZeroTheme.darkColors(it.palette) }
        schemes.forEach { (name, scheme) ->
            scheme.pairs().forEach { (role, pair) -> assertContrast("$name $role", 4.5, pair.first, pair.second) }
        }
    }

    private fun ColorScheme.pairs() =
        mapOf(
            "primary" to (onPrimary to primary),
            "primaryContainer" to (onPrimaryContainer to primaryContainer),
            "secondary" to (onSecondary to secondary),
            "secondaryContainer" to (onSecondaryContainer to secondaryContainer),
            "tertiary" to (onTertiary to tertiary),
            "tertiaryContainer" to (onTertiaryContainer to tertiaryContainer),
            "background" to (onBackground to background),
            "surface" to (onSurface to surface),
            "surfaceVariant" to (onSurfaceVariant to surfaceVariant),
            "inverseSurface" to (inverseOnSurface to inverseSurface),
            "inversePrimary" to (inversePrimary to inverseSurface),
            "error" to (onError to error),
            "errorContainer" to (onErrorContainer to errorContainer),
        )

    @Test
    fun `pure black changes the base and keeps the graphite surfaces`() {
        val scheme = ZeroTheme.DarkColors.pureBlack(true)

        assertEquals(List(4) { Color.Black }, listOf(scheme.background, scheme.surface, scheme.surfaceDim, scheme.surfaceContainerLowest))
        assertEquals(
            ZeroPalette.Dark.surfaces.drop(1),
            listOf(scheme.surfaceContainerLow, scheme.surfaceContainer, scheme.surfaceContainerHigh, scheme.surfaceContainerHighest),
        )
    }
}
