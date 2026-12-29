package re.muwmix.yuma.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Identidade ZERO: preto profundo, grafite nas superfícies e dourado nos destaques.
 *
 * É o tema padrão do app; os outros estão em [ZeroSkin]. O tema dinâmico pela capa, as paletas,
 * o modo claro e o preto puro continuam disponíveis em Aparência; escolher qualquer um deles
 * substitui este esquema.
 */
object ZeroTheme {
    /** Valor salvo em CustomThemeColorKey para a paleta ZERO. */
    const val PREFERENCE_VALUE = "zero"

    val DarkColors: ColorScheme =
        darkColors(
            palette = ZeroPalette.Dark,
            inverseSurface = Color(0xFFECE8DF),
            inverseOnSurface = Color(0xFF1A1917),
            inversePrimary = ZeroPalette.Light.gold,
        )

    val LightColors: ColorScheme =
        ZeroPalette.Light.run {
            lightColorScheme(
                primary = gold,
                onPrimary = onGold,
                primaryContainer = goldTint,
                onPrimaryContainer = goldStrong,
                inversePrimary = ZeroPalette.Dark.gold,
                secondary = text2,
                onSecondary = Color.White,
                secondaryContainer = goldTint,
                onSecondaryContainer = goldStrong,
                tertiary = text3,
                onTertiary = Color.White,
                tertiaryContainer = surface4,
                onTertiaryContainer = text,
                background = base,
                onBackground = text,
                surface = base,
                onSurface = text,
                surfaceVariant = surface4,
                onSurfaceVariant = text2,
                surfaceTint = text,
                inverseSurface = Color(0xFF31302C),
                inverseOnSurface = Color(0xFFF4F0E7),
                error = error,
                onError = onError,
                errorContainer = errorTint,
                onErrorContainer = onErrorTint,
                outline = outline,
                outlineVariant = line,
                scrim = Color.Black,
                surfaceBright = base,
                surfaceDim = Color(0xFFDCD8CF),
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = surface1,
                surfaceContainer = surface2,
                surfaceContainerHigh = surface3,
                surfaceContainerHighest = surface4,
            )
        }

    fun colors(darkTheme: Boolean): ColorScheme = if (darkTheme) DarkColors else LightColors

    /** Papéis do Material a partir de uma paleta escura: a dos outros temas e a do Eclipse com a cor da capa. */
    fun darkColors(
        palette: ZeroPalette,
        inverseSurface: Color = palette.text,
        inverseOnSurface: Color = palette.surface1,
        inversePrimary: Color = palette.gold.towards(Color.Black) { contrast(it, inverseSurface) >= 5f },
    ): ColorScheme =
        with(palette) {
            darkColorScheme(
                primary = gold,
                onPrimary = onGold,
                primaryContainer = goldTint,
                onPrimaryContainer = goldStrong,
                inversePrimary = inversePrimary,
                // Linhas de lista e cartões escrevem o artista em `secondary`: é texto de apoio, não destaque.
                secondary = text2,
                onSecondary = base,
                secondaryContainer = goldTint,
                onSecondaryContainer = goldStrong,
                tertiary = text3,
                onTertiary = base,
                tertiaryContainer = surface4,
                onTertiaryContainer = text,
                background = base,
                onBackground = text,
                surface = base,
                onSurface = text,
                surfaceVariant = surface4,
                onSurfaceVariant = text2,
                // Neutro: com o dourado aqui, toda superfície elevada ficava amarelada.
                surfaceTint = text,
                inverseSurface = inverseSurface,
                inverseOnSurface = inverseOnSurface,
                error = error,
                onError = onError,
                errorContainer = errorTint,
                onErrorContainer = onErrorTint,
                outline = outline,
                outlineVariant = line,
                scrim = Color.Black,
                surfaceBright = surface4,
                surfaceDim = base,
                surfaceContainerLowest = base,
                surfaceContainerLow = surface1,
                surfaceContainer = surface2,
                surfaceContainerHigh = surface3,
                surfaceContainerHighest = surface4,
            )
        }
}
