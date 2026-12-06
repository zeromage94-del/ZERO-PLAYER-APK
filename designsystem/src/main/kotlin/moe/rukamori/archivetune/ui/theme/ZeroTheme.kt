package moe.rukamori.archivetune.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Identidade ZERO: preto profundo, grafite nas superfícies e dourado nos destaques.
 *
 * É o tema padrão do app. O tema dinâmico pela capa, as paletas, o modo claro e o preto puro
 * continuam disponíveis em Aparência; escolher qualquer um deles substitui este esquema.
 */
object ZeroTheme {
    /** Valor salvo em CustomThemeColorKey para a paleta ZERO. */
    const val PREFERENCE_VALUE = "zero"

    val Gold = Color(0xFFD4AF37)
    val GoldSoft = Color(0xFFE6C766)
    val GoldDeep = Color(0xFF8A6A10)
    val Black = Color(0xFF050505)
    val Graphite = Color(0xFF141415)
    val GraphiteHigh = Color(0xFF1B1B1C)
    val Ink = Color(0xFFF2F0E8)
    val InkSoft = Color(0xFFB9B4AA)

    val DarkColors: ColorScheme = darkColorScheme(
        primary = Gold,
        onPrimary = Color(0xFF1F1600),
        primaryContainer = Color(0xFF3A2E0A),
        onPrimaryContainer = Color(0xFFF3DE9A),
        inversePrimary = Color(0xFF7A5F12),
        secondary = Color(0xFFC9B37A),
        onSecondary = Color(0xFF241B05),
        secondaryContainer = Color(0xFF2A2416),
        onSecondaryContainer = Color(0xFFEADFC0),
        tertiary = Color(0xFFA8A29A),
        onTertiary = Color(0xFF1A1815),
        tertiaryContainer = Color(0xFF2B2925),
        onTertiaryContainer = Color(0xFFE2DED6),
        background = Black,
        onBackground = Ink,
        surface = Color(0xFF070707),
        onSurface = Ink,
        surfaceVariant = Color(0xFF232220),
        onSurfaceVariant = InkSoft,
        surfaceTint = Gold,
        inverseSurface = Color(0xFFECE8DF),
        inverseOnSurface = Color(0xFF1A1917),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF6E6A62),
        outlineVariant = Color(0xFF34322E),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF2A2927),
        surfaceDim = Color(0xFF070707),
        surfaceContainerLowest = Color(0xFF030303),
        surfaceContainerLow = Color(0xFF0E0E0F),
        surfaceContainer = Graphite,
        surfaceContainerHigh = GraphiteHigh,
        surfaceContainerHighest = Color(0xFF242425),
    )

    val LightColors: ColorScheme = lightColorScheme(
        primary = GoldDeep,
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFF6E3A8),
        onPrimaryContainer = Color(0xFF2A1F00),
        inversePrimary = Gold,
        secondary = Color(0xFF6F5E36),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF1E3C2),
        onSecondaryContainer = Color(0xFF261A00),
        tertiary = Color(0xFF5F5B54),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE6E1D8),
        onTertiaryContainer = Color(0xFF1C1B18),
        background = Color(0xFFFBF8F1),
        onBackground = Color(0xFF1C1B18),
        surface = Color(0xFFFBF8F1),
        onSurface = Color(0xFF1C1B18),
        surfaceVariant = Color(0xFFE9E4D9),
        onSurfaceVariant = Color(0xFF4B473F),
        surfaceTint = GoldDeep,
        inverseSurface = Color(0xFF31302C),
        inverseOnSurface = Color(0xFFF4F0E7),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF7C776D),
        outlineVariant = Color(0xFFCDC7BB),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFFBF8F1),
        surfaceDim = Color(0xFFDCD8CF),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF6F2EA),
        surfaceContainer = Color(0xFFF0ECE3),
        surfaceContainerHigh = Color(0xFFEAE6DD),
        surfaceContainerHighest = Color(0xFFE4E0D7),
    )

    fun colors(darkTheme: Boolean): ColorScheme = if (darkTheme) DarkColors else LightColors
}
