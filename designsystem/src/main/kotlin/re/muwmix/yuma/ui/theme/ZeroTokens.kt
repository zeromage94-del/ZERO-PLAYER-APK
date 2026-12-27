package re.muwmix.yuma.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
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
    }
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
