package re.muwmix.yuma.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Cores da identidade ZERO. O papel de cada uma e o contraste medido estão em
 * `docs/redesign/design-system.md`, seção b.1; ZeroPaletteTest recalcula os contrastes.
 */
@Immutable
class ZeroPalette(
    /** Fundo do app. */
    val base: Color,
    /** Grupos de linhas e faixas de seção. */
    val surface1: Color,
    /** Cartões, mini-player e barra inferior. */
    val surface2: Color,
    /** Folhas, diálogos e menus. */
    val surface3: Color,
    /** Campo de busca, botão secundário e linha pressionada. */
    val surface4: Color,
    /** Separação decorativa. Nunca é a única pista de um controle. */
    val line: Color,
    /** Borda de campo, chave desligada, opção não escolhida. */
    val outline: Color,
    val text: Color,
    /** Artista, metadados e motivo de um controle desativado. */
    val text2: Color,
    val text3: Color,
    /** O que toca, o que está selecionado, a ação principal da tela e o áudio acima de 16-bit. */
    val gold: Color,
    /** Dourado pressionado e texto sobre [goldTint]. */
    val goldStrong: Color,
    val onGold: Color,
    /** Fundo de chip ou opção selecionada. */
    val goldTint: Color,
    val error: Color,
    val onError: Color,
    val errorTint: Color,
    val onErrorTint: Color,
    val warning: Color,
    val success: Color,
) {
    val surfaces: List<Color> get() = listOf(base, surface1, surface2, surface3, surface4)

    /**
     * A mesma paleta escura com outro destaque. A cor é clareada só até ficar legível em todas as
     * superfícies, então qualquer capa serve de origem.
     */
    fun withAccent(seed: Color): ZeroPalette {
        val accent = seed.towards(Color.White) { candidate -> surfaces.all { contrast(candidate, it) >= ACCENT_CONTRAST } }
        val tint = lerp(surface2, accent, TINT_FRACTION)
        return ZeroPalette(
            base = base,
            surface1 = surface1,
            surface2 = surface2,
            surface3 = surface3,
            surface4 = surface4,
            line = line,
            outline = outline,
            text = text,
            text2 = text2,
            text3 = text3,
            gold = accent,
            goldStrong = lerp(accent, Color.White, STRONG_FRACTION).towards(Color.White) { contrast(it, tint) >= ACCENT_CONTRAST },
            onGold = lerp(accent, Color.Black, ON_ACCENT_FRACTION).towards(Color.Black) { contrast(it, accent) >= ACCENT_CONTRAST },
            goldTint = tint,
            error = error,
            onError = onError,
            errorTint = errorTint,
            onErrorTint = onErrorTint,
            warning = warning,
            success = success,
        )
    }

    companion object {
        val Dark =
            ZeroPalette(
                base = Color(0xFF050505),
                surface1 = Color(0xFF0F0F10),
                surface2 = Color(0xFF18181A),
                surface3 = Color(0xFF212123),
                surface4 = Color(0xFF2C2C2F),
                line = Color(0xFF2F2E2C),
                outline = Color(0xFF7D786E),
                text = Color(0xFFF2F0E8),
                text2 = Color(0xFFB9B4AA),
                text3 = Color(0xFF9A958B),
                gold = Color(0xFFD9BC74),
                goldStrong = Color(0xFFEED9A3),
                onGold = Color(0xFF1C1504),
                goldTint = Color(0xFF2B2413),
                error = Color(0xFFF4A09A),
                onError = Color(0xFF3A1614),
                errorTint = Color(0xFF3A1614),
                onErrorTint = Color(0xFFF4A09A),
                warning = Color(0xFFF2AC6C),
                success = Color(0xFF93CFA1),
            )

        val Light =
            ZeroPalette(
                base = Color(0xFFFBF8F1),
                surface1 = Color(0xFFF6F2EA),
                surface2 = Color(0xFFF0ECE3),
                surface3 = Color(0xFFEAE6DD),
                surface4 = Color(0xFFE4E0D7),
                line = Color(0xFFCDC7BB),
                outline = Color(0xFF7C776D),
                text = Color(0xFF1C1B18),
                text2 = Color(0xFF4B473F),
                text3 = Color(0xFF666157),
                gold = Color(0xFF7A5D0C),
                goldStrong = Color(0xFF5E4707),
                onGold = Color(0xFFFFFFFF),
                goldTint = Color(0xFFF6E3A8),
                error = Color(0xFFB3261E),
                onError = Color(0xFFFFFFFF),
                errorTint = Color(0xFFFFDAD6),
                onErrorTint = Color(0xFF410002),
                warning = Color(0xFF8A4B00),
                success = Color(0xFF1F6B35),
            )

        /** Noite azul da abertura, com o branco quente das estrelas nos detalhes. */
        val Constellation =
            ZeroPalette(
                base = Color(0xFF060912),
                surface1 = Color(0xFF0C111D),
                surface2 = Color(0xFF131A29),
                surface3 = Color(0xFF1B2436),
                surface4 = Color(0xFF263148),
                line = Color(0xFF2A3448),
                outline = Color(0xFF74819B),
                text = Color(0xFFEEF1F8),
                text2 = Color(0xFFB3BCCF),
                text3 = Color(0xFF929DB4),
                gold = Color(0xFFA9C8FF),
                goldStrong = Color(0xFFD3E3FF),
                onGold = Color(0xFF0A1730),
                goldTint = Color(0xFF172642),
                error = Color(0xFFF4A09A),
                onError = Color(0xFF3A1614),
                errorTint = Color(0xFF3A1614),
                onErrorTint = Color(0xFFF4A09A),
                warning = Color(0xFFF2AC6C),
                success = Color(0xFF93CFA1),
            )

        /** Grafite e vermelho. O erro passa a âmbar para não se confundir com o destaque. */
        val Overclock =
            ZeroPalette(
                base = Color(0xFF060607),
                surface1 = Color(0xFF0E0E10),
                surface2 = Color(0xFF17171A),
                surface3 = Color(0xFF202024),
                surface4 = Color(0xFF28282D),
                line = Color(0xFF33333A),
                outline = Color(0xFF7E7E88),
                text = Color(0xFFF4F4F6),
                text2 = Color(0xFFB8B8C0),
                text3 = Color(0xFF96969F),
                gold = Color(0xFFFF4E5C),
                goldStrong = Color(0xFFFF8C96),
                onGold = Color(0xFF1C0003),
                goldTint = Color(0xFF35090E),
                error = Color(0xFFFFB84D),
                onError = Color(0xFF2A1A00),
                errorTint = Color(0xFF33240A),
                onErrorTint = Color(0xFFFFB84D),
                warning = Color(0xFFF6DE7A),
                success = Color(0xFF7FD8A0),
            )

        /** Vidro preto e a luz azul do mostrador de um receiver antigo. */
        val Receiver =
            ZeroPalette(
                base = Color(0xFF05080A),
                surface1 = Color(0xFF0B1013),
                surface2 = Color(0xFF12191D),
                surface3 = Color(0xFF1A2328),
                surface4 = Color(0xFF243036),
                line = Color(0xFF2A363C),
                outline = Color(0xFF71848C),
                text = Color(0xFFE8F2F2),
                text2 = Color(0xFFAEBFC2),
                text3 = Color(0xFF8B9EA2),
                gold = Color(0xFF55C6F2),
                goldStrong = Color(0xFFA8E5FA),
                onGold = Color(0xFF02202C),
                goldTint = Color(0xFF0C2A36),
                error = Color(0xFFF4A09A),
                onError = Color(0xFF3A1614),
                errorTint = Color(0xFF3A1614),
                onErrorTint = Color(0xFFF4A09A),
                warning = Color(0xFFF2AC6C),
                success = Color(0xFF93CFA1),
            )

        /** Preto total. O destaque daqui só vale sem música: tocando, ele vem da capa por [withAccent]. */
        val Eclipse =
            ZeroPalette(
                base = Color(0xFF000000),
                surface1 = Color(0xFF000000),
                surface2 = Color(0xFF0B0B0B),
                surface3 = Color(0xFF151515),
                surface4 = Color(0xFF202020),
                line = Color(0xFF2B2B2B),
                outline = Color(0xFF7C7C7C),
                text = Color(0xFFFFFFFF),
                text2 = Color(0xFFB5B5B5),
                text3 = Color(0xFF949494),
                gold = Color(0xFFFF9A70),
                goldStrong = Color(0xFFFFC9B0),
                onGold = Color(0xFF2A0E02),
                goldTint = Color(0xFF33170B),
                error = Color(0xFFF4A09A),
                onError = Color(0xFF3A1614),
                errorTint = Color(0xFF3A1614),
                onErrorTint = Color(0xFFF4A09A),
                warning = Color(0xFFF2AC6C),
                success = Color(0xFF93CFA1),
            )
    }
}

private const val ACCENT_CONTRAST = 5f
private const val TINT_FRACTION = 0.18f
private const val STRONG_FRACTION = 0.45f
private const val ON_ACCENT_FRACTION = 0.88f
private const val BLEND_STEPS = 20

/** Contraste WCAG entre duas cores opacas. */
internal fun contrast(
    a: Color,
    b: Color,
): Float {
    val first = a.luminance() + 0.05f
    val second = b.luminance() + 0.05f
    return maxOf(first, second) / minOf(first, second)
}

/** Mistura com [target] em passos até [isReadable] valer. */
internal fun Color.towards(
    target: Color,
    isReadable: (Color) -> Boolean,
): Color {
    for (step in 0..BLEND_STEPS) {
        val candidate = lerp(this, target, step / BLEND_STEPS.toFloat())
        if (isReadable(candidate)) return candidate
    }
    return target
}

/** Os cinco raios do app. O quinto, "total", é `CircleShape`. */
object ZeroRadius {
    /** Capa em linha e selo. */
    val Small = 6.dp

    /** Capa em cartão, cartão e campo. */
    val Medium = 12.dp

    /** Capa do player, grupo de linhas e mini-player. */
    val Large = 16.dp

    /** Cantos de cima de folhas e diálogos. */
    val Sheet = 24.dp
}
