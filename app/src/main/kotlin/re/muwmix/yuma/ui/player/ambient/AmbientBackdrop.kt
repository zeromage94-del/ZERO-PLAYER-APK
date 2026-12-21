/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.ambient

import android.os.Build
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

private const val LoopSeconds = 52f
private const val Downscale = 4
private const val StepsPerSecond = 30f

@Composable
fun rememberAmbientClock(running: Boolean = true): () -> Float {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        // continua de onde parou: pausar e retomar (música pausada, player fechado) não dá salto
        val resumeFrom = time.floatValue
        var startNanos = -1L
        while (isActive) {
            withInfiniteAnimationFrameNanos { nanos ->
                if (startNanos < 0L) startNanos = nanos
                val elapsedSec = (nanos - startNanos) / 1_000_000_000f
                // In steps: the frames between two of them change nothing and do not draw it again.
                time.floatValue = floor((resumeFrom + elapsedSec) % LoopSeconds * StepsPerSecond) / StepsPerSecond
            }
        }
    }
    return { time.floatValue }
}

@Composable
fun AmbientBackdrop(
    colors: AmbientColors,
    modifier: Modifier = Modifier,
    running: Boolean = true,
    time: () -> Float = rememberAmbientClock(running),
) {
    val currentTime by rememberUpdatedState(time)
    // Shader por instância (sem estado global compartilhado entre telas); null se o driver rejeitar o AGSL.
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) createAgslShaderOrNull(AmbientShaderSource) else null }

    Spacer(
        modifier = modifier
            .downscaledLayer()
            .then(
                if (shader != null && Build.VERSION.SDK_INT >= 33) {
                    Modifier.drawWithCache {
                        val brush = ShaderBrush(shader.asAgslPaintShader())
                        onDrawBehind {
                            if (size.width < 1f || size.height < 1f) return@onDrawBehind
                            // Tempo lido só na fase de desenho: avança o quadro sem recompor.
                            val t = currentTime()
                            shader.setAgslUniform("resolution", size.width, size.height)
                            shader.setAgslUniform("time", t)
                            shader.setAgslColorUniform("seamLeft", colors.tone(ToneSeamLeft).toArgb())
                            shader.setAgslColorUniform("seamRight", colors.tone(ToneSeamRight).toArgb())
                            shader.setAgslColorUniform("deep", colors.tone(ToneDeep).toArgb())
                            shader.setAgslColorUniform("accent", colors.tone(ToneAccent).toArgb())
                            drawRect(brush)
                        }
                    }
                } else {
                    Modifier.drawWithCache {
                        val deep = colors.tone(ToneDeep)
                        val radius = (size.maxDimension * 0.55f).coerceAtLeast(1f)
                        val seamLeft = colors.tone(ToneSeamLeft)
                        val seamRight = colors.tone(ToneSeamRight)
                        val accent = colors.tone(ToneAccent)
                        // Gradientes criados uma vez por tamanho/cores; por quadro só a posição muda.
                        val radialLeft = Brush.radialGradient(listOf(seamLeft, seamLeft.copy(alpha = 0f)), Offset.Zero, radius)
                        val radialRight = Brush.radialGradient(listOf(seamRight, seamRight.copy(alpha = 0f)), Offset.Zero, radius)
                        val radialAccent = Brush.radialGradient(listOf(accent, accent.copy(alpha = 0f)), Offset.Zero, radius)
                        onDrawBehind {
                            if (size.width < 1f || size.height < 1f) return@onDrawBehind
                            drawRect(deep)
                            val t = currentTime() * (2f * PI.toFloat() / LoopSeconds)
                            translate(size.width * (0.24f + 0.18f * sin(t * 2.0f + 0.4f)), size.height * (0.58f + 0.12f * cos(t * 4.0f))) {
                                drawCircle(radialLeft, radius = radius, center = Offset.Zero)
                            }
                            translate(size.width * (0.76f + 0.18f * cos(t * 2.0f + 1.3f)), size.height * (0.60f + 0.12f * sin(t * 4.0f + 0.7f))) {
                                drawCircle(radialRight, radius = radius, center = Offset.Zero)
                            }
                            translate(size.width * (0.54f + 0.24f * sin(t * 2.0f + 3.4f)), size.height * (0.42f + 0.18f * cos(t * 4.0f + 0.4f))) {
                                drawCircle(radialAccent, radius = radius, center = Offset.Zero)
                            }
                        }
                    }
                }
            ),
    )
}

private fun Modifier.downscaledLayer(): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val small = measurable.measure(
        Constraints.fixed(
            ((width + Downscale - 1) / Downscale).coerceAtLeast(1),
            ((height + Downscale - 1) / Downscale).coerceAtLeast(1),
        )
    )
    layout(width, height) {
        small.placeWithLayer(0, 0) {
            scaleX = Downscale.toFloat()
            scaleY = Downscale.toFloat()
            transformOrigin = TransformOrigin(0f, 0f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}

private const val AmbientShaderSource = """
uniform float2 resolution;
uniform float time;
layout(color) uniform float4 seamLeft;
layout(color) uniform float4 seamRight;
layout(color) uniform float4 deep;
layout(color) uniform float4 accent;

float pool(float2 p, float2 centre, float spread) {
    float2 d = p - centre;
    return exp(-dot(d, d) * spread);
}

half4 main(float2 fragCoord) {
    float2 safeRes = max(resolution, float2(1.0));
    float2 uv = fragCoord / safeRes;
    float aspect = safeRes.y / safeRes.x;
    float2 p = float2(uv.x, uv.y * aspect);
    // Tudo em float até o retorno: misturar half e float quebrava a compilação no Vulkan da Adreno.
    float w = 6.2831853 / 26.0;
    float t = time;

    float3 col = deep.rgb;

    float2 pLeft = float2(0.25 + 0.25 * sin(t * w + 0.4), (0.75 + 0.18 * cos(t * w * 2.0)) * aspect);
    col = mix(col, seamLeft.rgb, pool(p, pLeft, 1.6) * 0.85);

    float waveY = 0.50 + 0.24 * sin(t * w + 1.3) + 0.14 * sin(uv.x * 4.0 + t * w * 2.0);
    float distToRibbon = abs(uv.y - waveY);
    col = mix(col, seamRight.rgb, exp(-distToRibbon * distToRibbon * 24.0) * 0.88);

    float2 pLight = float2(0.48 + 0.36 * sin(t * w * 2.0 + 2.6), (0.50 + 0.34 * cos(t * w + 0.9)) * aspect);
    col = mix(col, accent.rgb, pool(p, pLight, 2.0) * 0.80);

    float2 c = uv - float2(0.5);
    col *= 1.0 - dot(c, c) * 0.22;
    col *= 1.0 - 0.16 * smoothstep(0.65, 1.0, uv.y);

    // Grão por sequência R2 (sem sin() de argumento grande, estável em GPUs mediump).
    float grain = fract(dot(fragCoord, float2(0.7548776662, 0.5698402909)));
    col += (grain - 0.5) / 255.0;
    col = clamp(col, float3(0.0), float3(1.0));
    return half4(float4(col, 1.0));
}
"""
