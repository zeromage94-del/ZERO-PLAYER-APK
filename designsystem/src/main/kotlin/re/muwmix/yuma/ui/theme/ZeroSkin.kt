package re.muwmix.yuma.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Tema visual do app: além das cores, muda o fundo, as formas, o player e a abertura. Nenhum mexe no áudio.
 *
 * [preferenceValue] é o que fica salvo em `CustomThemeColorKey`, a mesma chave que guarda uma cor avulsa.
 */
enum class ZeroSkin(
    val preferenceValue: String,
) {
    /** Preto, grafite e dourado. É o padrão e o único que também tem modo claro. */
    ZERO(ZeroTheme.PREFERENCE_VALUE),

    /** Céu da abertura no app inteiro. */
    CONSTELLATION("constellation"),

    /** Visual gamer: vermelho, cantos cortados e capa em pontos de LED. */
    OVERCLOCK("overclock"),

    /** Aparelho de som antigo, com ponteiro de qualidade. */
    RECEIVER("receiver"),

    /** Preto total, com o destaque tirado da capa. */
    ECLIPSE("eclipse"),
    ;

    val isDarkOnly: Boolean get() = this != ZERO

    val palette: ZeroPalette
        get() =
            when (this) {
                ZERO -> ZeroPalette.Dark
                CONSTELLATION -> ZeroPalette.Constellation
                OVERCLOCK -> ZeroPalette.Overclock
                RECEIVER -> ZeroPalette.Receiver
                ECLIPSE -> ZeroPalette.Eclipse
            }

    companion object {
        fun fromPreference(value: String): ZeroSkin? = entries.firstOrNull { it.preferenceValue == value }
    }
}

val ZeroSkin?.hasCutCorners: Boolean get() = this == ZeroSkin.OVERCLOCK

/** Traduz um raio do design system para o canto do tema. Sem tema (cor avulsa ou cor da capa), vale o próprio raio. */
fun ZeroSkin?.corner(radius: Dp): Dp =
    when (this) {
        ZeroSkin.OVERCLOCK -> (radius * OVERCLOCK_CUT_FRACTION).coerceAtMost(OverclockMaxCut)
        ZeroSkin.RECEIVER ->
            when {
                radius <= 0.dp -> 0.dp
                radius <= ZeroRadius.Small -> 3.dp
                radius <= ZeroRadius.Medium -> 4.dp
                else -> 6.dp
            }
        else -> radius
    }

fun ZeroSkin?.shape(radius: Dp): CornerBasedShape {
    val corner = corner(radius)
    return if (hasCutCorners) {
        CutCornerShape(topStart = 0.dp, topEnd = corner, bottomEnd = 0.dp, bottomStart = corner)
    } else {
        RoundedCornerShape(corner)
    }
}

/** Tema em uso, ou `null` quando o usuário escolheu uma cor avulsa ou a cor da capa. */
val LocalZeroSkin = staticCompositionLocalOf<ZeroSkin?> { null }

/** Paleta escura do tema em uso. O player lê direto daqui porque é escuro também no modo claro. */
val LocalZeroPalette = staticCompositionLocalOf { ZeroPalette.Dark }

@Composable
@ReadOnlyComposable
fun zeroShape(radius: Dp): CornerBasedShape = LocalZeroSkin.current.shape(radius)

/** Grupo de linhas ou folha presa embaixo: um raio nos cantos de cima e outro nos de baixo. */
@Composable
@ReadOnlyComposable
fun zeroGroupShape(
    top: Dp,
    bottom: Dp,
): CornerBasedShape {
    val lower = zeroShape(bottom)
    return zeroShape(top).copy(bottomStart = lower.bottomStart, bottomEnd = lower.bottomEnd)
}

/** Chip, botão e pílula: redondos, menos nos temas de canto reto. */
@Composable
@ReadOnlyComposable
fun zeroPillShape(): Shape =
    when (LocalZeroSkin.current) {
        ZeroSkin.OVERCLOCK, ZeroSkin.RECEIVER -> zeroShape(ZeroRadius.Medium)
        else -> CircleShape
    }

/** Botão que muda de forma ao ser apertado. Nos temas de canto reto ele não muda. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun zeroButtonShapes(): ButtonShapes =
    when (LocalZeroSkin.current) {
        ZeroSkin.OVERCLOCK, ZeroSkin.RECEIVER -> ButtonDefaults.shapes(shape = zeroPillShape(), pressedShape = zeroPillShape())
        else -> ButtonDefaults.shapes()
    }

/** Paleta que combina com a superfície atual, clara ou escura. */
@Composable
@ReadOnlyComposable
fun zeroPalette(): ZeroPalette =
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) ZeroPalette.Light else LocalZeroPalette.current

private const val OVERCLOCK_CUT_FRACTION = 0.75f
private val OverclockMaxCut = 18.dp
