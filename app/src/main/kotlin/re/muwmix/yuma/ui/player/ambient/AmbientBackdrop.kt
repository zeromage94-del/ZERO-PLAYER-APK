/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.ambient

import android.os.Build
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import re.muwmix.yuma.LocalAnimationsDisabled
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val LoopSeconds = 52f
private const val Downscale = 4
private const val AmbientFrameDelayMs = 33L

@Composable
fun rememberAmbientClock(running: Boolean = true): () -> Float {
    val time = remember { mutableFloatStateOf(0f) }
    val animationsDisabled = LocalAnimationsDisabled.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val effectiveRunning = running && !animationsDisabled

    LaunchedEffect(lifecycleOwner, effectiveRunning) {
        if (!effectiveRunning) return@LaunchedEffect
        // Usa delay(33ms) dentro de repeatOnLifecycle(RESUMED) em vez de withInfiniteAnimationFrameNanos:
        // libera o Choreographer de 120 Hz para painéis LTPO/VRR economizarem bateria sem salto ao retomar.
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = System.nanoTime()
            while (isActive) {
                delay(AmbientFrameDelayMs)
                val now = System.nanoTime()
                val elapsedSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.25f)
                lastNanos = now
                time.floatValue = (time.floatValue + elapsedSec) % LoopSeconds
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

    // Sem preferredFrameRate(Normal): o clock já limita os redesenhos a ~30 fps via delay(33ms),
    // evitando que o Compose alterne o voto ARR entre -3.0 e NaN a cada frame VSync (~60x/s).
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
                        val radius = (size.maxDimension * 0.55f).coerceAtLeast(1f)
                        // Um só gradiente branco por tamanho; ColorFilter cacheado por ARGB (zero alocação por quadro).
                        val radial = Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), Offset.Zero, radius)
                        var cachedLeftArgb = Int.MIN_VALUE
                        var cachedLeftFilter: ColorFilter? = null
                        var cachedRightArgb = Int.MIN_VALUE
                        var cachedRightFilter: ColorFilter? = null
                        var cachedAccentArgb = Int.MIN_VALUE
                        var cachedAccentFilter: ColorFilter? = null
                        onDrawBehind {
                            if (size.width < 1f || size.height < 1f) return@onDrawBehind
                            drawRect(colors.tone(ToneDeep))
                            val t = currentTime() * (2f * PI.toFloat() / LoopSeconds)
                            val leftColor = colors.tone(ToneSeamLeft)
                            val leftArgb = leftColor.toArgb()
                            if (leftArgb != cachedLeftArgb || cachedLeftFilter == null) {
                                cachedLeftArgb = leftArgb
                                cachedLeftFilter = ColorFilter.tint(leftColor)
                            }
                            val rightColor = colors.tone(ToneSeamRight)
                            val rightArgb = rightColor.toArgb()
                            if (rightArgb != cachedRightArgb || cachedRightFilter == null) {
                                cachedRightArgb = rightArgb
                                cachedRightFilter = ColorFilter.tint(rightColor)
                            }
                            val accentColor = colors.tone(ToneAccent)
                            val accentArgb = accentColor.toArgb()
                            if (accentArgb != cachedAccentArgb || cachedAccentFilter == null) {
                                cachedAccentArgb = accentArgb
                                cachedAccentFilter = ColorFilter.tint(accentColor)
                            }
                            translate(size.width * (0.24f + 0.18f * sin(t * 2.0f + 0.4f)), size.height * (0.58f + 0.12f * cos(t * 4.0f))) {
                                drawCircle(radial, radius, Offset.Zero, colorFilter = cachedLeftFilter)
                            }
                            translate(size.width * (0.76f + 0.18f * cos(t * 2.0f + 1.3f)), size.height * (0.60f + 0.12f * sin(t * 4.0f + 0.7f))) {
                                drawCircle(radial, radius, Offset.Zero, colorFilter = cachedRightFilter)
                            }
                            translate(size.width * (0.54f + 0.24f * sin(t * 2.0f + 3.4f)), size.height * (0.42f + 0.18f * cos(t * 4.0f + 0.4f))) {
                                drawCircle(radial, radius, Offset.Zero, colorFilter = cachedAccentFilter)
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
layout(color) uniform half4 seamLeft;
layout(color) uniform half4 seamRight;
layout(color) uniform half4 deep;
layout(color) uniform half4 accent;

float pool(float2 p, float2 centre, float spread) {
    float2 d = p - centre;
    return exp(-dot(d, d) * spread);
}

half4 main(float2 fragCoord) {
    float2 safeRes = max(resolution, float2(1.0));
    float2 uv = fragCoord / safeRes;
    float aspect = safeRes.y / safeRes.x;
    float2 p = float2(uv.x, uv.y * aspect);
    // Uniforms de cor em half4 (especificação AGSL) promovidos a float3 para aritmética estável no Adreno Vulkan.
    float w = 6.2831853 / 26.0;
    float t = time;

    float3 col = float3(deep.rgb);

    float2 pLeft = float2(0.25 + 0.25 * sin(t * w + 0.4), (0.75 + 0.18 * cos(t * w * 2.0)) * aspect);
    col = mix(col, float3(seamLeft.rgb), pool(p, pLeft, 1.6) * 0.85);

    float waveY = 0.50 + 0.24 * sin(t * w + 1.3) + 0.14 * sin(uv.x * 4.0 + t * w * 2.0);
    float distToRibbon = abs(uv.y - waveY);
    col = mix(col, float3(seamRight.rgb), exp(-distToRibbon * distToRibbon * 24.0) * 0.88);

    float2 pLight = float2(0.48 + 0.36 * sin(t * w * 2.0 + 2.6), (0.50 + 0.34 * cos(t * w + 0.9)) * aspect);
    col = mix(col, float3(accent.rgb), pool(p, pLight, 2.0) * 0.80);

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
