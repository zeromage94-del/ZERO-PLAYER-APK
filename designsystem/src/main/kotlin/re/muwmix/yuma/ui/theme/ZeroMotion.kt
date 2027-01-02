package re.muwmix.yuma.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** Durações, curva e molas do app. O uso de cada uma está em `docs/redesign/design-system.md`, seção b.6. */
object ZeroMotion {
    /** Chip, selo e troca de ícone. */
    const val FastMs = 150

    /** Troca de aba e folha pequena. */
    const val StandardMs = 250

    /** Abrir coleção, título novo e mini-player a caminho do player. */
    const val WideMs = 350

    /** O fundo do tema acendendo quando a música começa e apagando quando ela para. */
    const val WakeMs = 900

    /** Rápida no começo e longa no fim: a tela responde na hora e assenta sem tranco. */
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun <T> fast(): FiniteAnimationSpec<T> = tween(FastMs, easing = Emphasized)

    fun <T> standard(): FiniteAnimationSpec<T> = tween(StandardMs, easing = Emphasized)

    fun <T> wide(): FiniteAnimationSpec<T> = tween(WideMs, easing = Emphasized)

    /** O que acompanha o dedo ou desliza de um lugar a outro: sem quique. */
    fun <T> glide(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)

    /** Ícone que chega: passa um pouco do ponto e volta. */
    fun <T> arrive(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.5f, stiffness = 520f)
}
