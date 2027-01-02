package re.muwmix.yuma.ui.skin

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.motion.rememberSceneLap
import re.muwmix.yuma.ui.scaffold.smoothstep
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.shape

/** Folga em volta da capa para a coroa do Eclipse. Nos outros temas a capa ocupa o espaço todo. */
internal val ZeroSkin?.coverInset: Dp get() = if (this == ZeroSkin.ECLIPSE) 20.dp else 0.dp

/** Capa grande do player. */
internal val ZeroSkin?.coverShape: Shape
    get() =
        when (this) {
            ZeroSkin.ECLIPSE -> CircleShape
            ZeroSkin.OVERCLOCK -> shape(ZeroRadius.Sheet)
            else -> shape(ZeroRadius.Large)
        }

/**
 * Coroa do Eclipse: o arco aceso é o tempo que já passou. Ela só mostra; quem busca um ponto da
 * música continua sendo a barra de tempo, que funciona com arraste e com leitor de tela.
 */
@Composable
internal fun EclipseCorona(
    progress: () -> Float,
    palette: ZeroPalette,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val radius = size.minDimension / 2f - 9.dp.toPx()
                val centerOffset = Offset(size.width / 2f, size.height / 2f)
                val topLeft = centerOffset - Offset(radius, radius)
                val arc = Size(radius * 2f, radius * 2f)
                val bgStroke = Stroke(1.5.dp.toPx())
                val strokes = CoronaStrokes.map { (width, alpha) ->
                    Stroke(width.toPx(), cap = StrokeCap.Round) to alpha
                }
                val dotRadius = 5.dp.toPx()
                onDrawBehind {
                    drawCircle(palette.line, radius, style = bgStroke)
                    val sweep = 360f * progress().coerceIn(0f, 1f)
                    if (sweep <= 0f) return@onDrawBehind
                    strokes.forEach { (stroke, alpha) ->
                        drawArc(palette.gold, -90f, sweep, false, topLeft, arc, alpha, stroke)
                    }
                    val angle = (sweep - 90f) * PI.toFloat() / 180f
                    drawCircle(palette.text, dotRadius, center + Offset(cos(angle), sin(angle)) * radius)
                }
            },
    )
}

/**
 * Parte de baixo da capa em pontos de LED, cortada na diagonal. Os pontos são desenhados uma vez por
 * capa; o que se mexe é só uma faixa de sombra por cima deles, e só com [running].
 */
@Composable
internal fun LedCoverOverlay(
    coverUrl: String?,
    palette: ZeroPalette,
    running: Boolean,
    isShown: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val matrix by produceState<ImageBitmap?>(null, coverUrl, palette) {
        value = null
        if (coverUrl == null) return@produceState
        value =
            withContext(Dispatchers.Default) {
                val request =
                    ImageRequest
                        .Builder(context)
                        .data(coverUrl)
                        .size(LED_COLUMNS, LED_COLUMNS)
                        .memoryCacheKey("led:$coverUrl")
                        .diskCacheKey(coverUrl)
                        .allowHardware(false)
                        .build()
                val cover = context.imageLoader.execute(request).image?.toBitmap()
                cover?.let { ledMatrix(it, palette).asImageBitmap() }
            }
    }
    // A capa que voa do mini-player não tem os pontos: eles acendem quando ela chega.
    val animationsDisabled = LocalAnimationsDisabled.current
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(isShown, matrix == null, animationsDisabled) {
        when {
            isShown && matrix != null -> if (animationsDisabled) reveal.snapTo(1f) else reveal.animateTo(1f, tween(420))
            else -> reveal.snapTo(0f)
        }
    }
    val lap = rememberSceneLap(running = running, lapMs = 3_600, restMs = 2_400)
    val image = matrix ?: return
    Canvas(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = reveal.value }
            .drawWithCache {
                val region = ledRegion(size)
                val period = size.width * 0.7f
                val wave =
                    Brush.linearGradient(
                        0f to Color.White,
                        0.5f to Color(0xFF6A6A6A),
                        1f to Color.White,
                        start = Offset.Zero,
                        end = Offset(period * 0.8f, period * 0.4f),
                        tileMode = TileMode.Repeated,
                    )
                val cut = 2.5.dp.toPx()
                onDrawBehind {
                    drawImage(
                        image = image,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        filterQuality = FilterQuality.Medium,
                    )
                    clipPath(region) {
                        // Um passo inteiro do degradê por volta: a emenda não aparece.
                        val step = smoothstep(0f, 1f, lap.floatValue)
                        translate(left = step * period) {
                            drawRect(
                                brush = wave,
                                topLeft = Offset(-period, 0f),
                                size = Size(size.width + period, size.height),
                                blendMode = BlendMode.Multiply,
                            )
                        }
                    }
                    drawLine(
                        color = palette.gold,
                        start = Offset(0f, size.height * LED_LEFT_TOP),
                        end = Offset(size.width, size.height * LED_RIGHT_TOP),
                        strokeWidth = cut,
                    )
                }
            },
    ) {}
}

private fun ledRegion(size: Size): Path =
    Path().apply {
        moveTo(0f, size.height * LED_LEFT_TOP)
        lineTo(size.width, size.height * LED_RIGHT_TOP)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }

/** Uma célula por ponto: quanto mais clara a capa ali, maior e mais quente o LED. */
internal fun ledMatrix(
    cover: Bitmap,
    palette: ZeroPalette,
): Bitmap {
    val side = LED_COLUMNS * LED_CELL_PX
    val pixels = IntArray(side * side)
    val board = LedBoard.toArgb()
    val lit = palette.gold.toArgb()
    val dim = LedDim.toArgb()
    val off = LedOff.toArgb()
    for (row in 0 until LED_COLUMNS) {
        for (column in 0 until LED_COLUMNS) {
            val edge = LED_LEFT_TOP + (LED_RIGHT_TOP - LED_LEFT_TOP) * ((column + 0.5f) / LED_COLUMNS)
            if ((row + 1f) / LED_COLUMNS <= edge) continue
            val sample = cover.getPixel(column * cover.width / LED_COLUMNS, row * cover.height / LED_COLUMNS)
            val light = ledLight(sample)
            val color = if (light > 0.45f) lit else if (light > 0.12f) dim else off
            val dot = (LED_CELL_PX * (0.34f + light * 0.5f)).toInt().coerceIn(3, LED_CELL_PX - 1)
            val margin = (LED_CELL_PX - dot) / 2
            for (y in 0 until LED_CELL_PX) {
                for (x in 0 until LED_CELL_PX) {
                    val pixelX = column * LED_CELL_PX + x
                    val pixelY = row * LED_CELL_PX + y
                    val limit = LED_LEFT_TOP + (LED_RIGHT_TOP - LED_LEFT_TOP) * (pixelX / side.toFloat())
                    if (pixelY < limit * side) continue
                    val isDot = x in margin until margin + dot && y in margin until margin + dot
                    pixels[pixelY * side + pixelX] = if (isDot) color else board
                }
            }
        }
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
}

/** Brilho de 0 a 1 com peso maior no vermelho, que é a cor do tema. */
internal fun ledLight(argb: Int): Float {
    val red = argb shr 16 and 0xFF
    val green = argb shr 8 and 0xFF
    val blue = argb and 0xFF
    return (red * 0.5f + green * 0.4f + blue * 0.1f) / 255f
}

private val CoronaStrokes = listOf(16.dp to 0.13f, 8.dp to 0.28f, 3.dp to 1f)
private const val LED_COLUMNS = 44
private const val LED_CELL_PX = 10
private const val LED_LEFT_TOP = 0.56f
private const val LED_RIGHT_TOP = 0.4f
private val LedBoard = Color(0xFF09090A)
private val LedDim = Color(0xFF6A1D26)
private val LedOff = Color(0xFF2A2A2F)
