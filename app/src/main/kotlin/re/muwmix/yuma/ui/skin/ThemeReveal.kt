package re.muwmix.yuma.ui.skin

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Troca de tema que se abre em círculo a partir do toque. Nulo onde a tela não está dentro do app, como numa prévia. */
internal val LocalThemeReveal = staticCompositionLocalOf<ThemeReveal?> { null }

/**
 * Fotografa a tela, troca o tema por baixo da foto e abre nela um círculo que cresce. Se a foto falhar,
 * o tema troca na hora, como sempre trocou.
 */
@Stable
internal class ThemeReveal(
    private val window: Window,
    private val scope: CoroutineScope,
) {
    var photo by mutableStateOf<ImageBitmap?>(null)
        private set
    var origin = Offset.Zero
        private set
    var scheme by mutableStateOf<ColorScheme?>(null)
    val progress = Animatable(0f)

    fun change(
        from: Offset,
        apply: () -> Unit,
    ) {
        // Segundo toque durante a abertura: o tema muda por baixo da mesma foto.
        if (photo != null) return apply()
        scope.launch {
            val before = scheme
            val shot = window.photograph()
            progress.snapTo(0f)
            origin = from
            photo = shot
            apply()
            if (shot == null) return@launch
            try {
                // O ajuste é gravado em disco antes de o tema mudar, e o tema novo leva uns quadros para se montar.
                withTimeoutOrNull(THEME_WAIT_MS) { snapshotFlow { scheme }.first { it !== before } }
                repeat(SETTLE_FRAMES) { withFrameNanos {} }
                progress.animateTo(1f, tween(REVEAL_MS, easing = FastOutSlowInEasing))
            } finally {
                photo = null
            }
        }
    }
}

@Composable
internal fun rememberThemeReveal(window: Window): ThemeReveal {
    val scope = rememberCoroutineScope()
    val reveal = remember(window, scope) { ThemeReveal(window, scope) }
    val scheme = MaterialTheme.colorScheme
    SideEffect { reveal.scheme = scheme }
    return reveal
}

/** A foto do tema antigo, por cima do app inteiro, com o círculo aberto nela. Não recebe toque. */
@Composable
internal fun ThemeRevealOverlay(reveal: ThemeReveal) {
    val photo = reveal.photo ?: return
    val edge = MaterialTheme.colorScheme.primary
    val hole = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val progress = reveal.progress.value
        val radius = farthestCorner(reveal.origin, size.width, size.height) * progress
        hole.reset()
        hole.addOval(Rect(reveal.origin, radius))
        clipPath(hole, ClipOp.Difference) { drawImage(photo) }
        if (radius > 0f) drawCircle(edge, radius, reveal.origin, alpha = 1f - progress, style = Stroke(3.dp.toPx()))
    }
}

/** Distância do toque ao canto mais longe: com este raio o círculo cobre a tela toda. */
internal fun farthestCorner(
    origin: Offset,
    width: Float,
    height: Float,
): Float = hypot(maxOf(origin.x, width - origin.x), maxOf(origin.y, height - origin.y))

private suspend fun Window.photograph(): ImageBitmap? {
    val view = peekDecorView() ?: return null
    if (view.width <= 0 || view.height <= 0) return null
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    val isCopied =
        withTimeoutOrNull(PHOTO_WAIT_MS) {
            suspendCancellableCoroutine { continuation ->
                try {
                    PixelCopy.request(
                        this@photograph,
                        bitmap,
                        { result -> if (continuation.isActive) continuation.resume(result == PixelCopy.SUCCESS) },
                        Handler(Looper.getMainLooper()),
                    )
                } catch (_: IllegalArgumentException) {
                    // A janela ainda não tem superfície, ou acabou de perder.
                    continuation.resume(false)
                }
            }
        }
    return if (isCopied == true) bitmap.asImageBitmap() else null
}

private const val REVEAL_MS = 620
private const val PHOTO_WAIT_MS = 250L
private const val THEME_WAIT_MS = 700L
private const val SETTLE_FRAMES = 3
