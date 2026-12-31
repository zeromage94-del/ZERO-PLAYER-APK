/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings.account.header

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.intellij.lang.annotations.Language
import re.muwmix.yuma.LocalAnimationsDisabled
import kotlin.math.exp

// ==========================================
// ANIMATION TIMING CONTROLS
// ==========================================
private const val GLOW_LOOP_DURATION_MS = 45000f
private const val GLOW_LOOP_DISTANCE = 4.0f
private const val GLOW_SPEED = GLOW_LOOP_DISTANCE / GLOW_LOOP_DURATION_MS

@Language("AGSL")
private const val AVATAR_WARP_SHADER = """
uniform float2 resolution;
uniform float time;
layout(color) uniform half4 baseColor;
uniform float hasAvatar;
uniform shader avatarTex;

// ==========================================
// LIGHT GEOMETRY & FALLOFF
// ==========================================
const float2 GLOW_CENTER = float2(0.50, 0.22);
const float GLOW_WIDTH = 0.90;
const float GLOW_HEIGHT = 1.10;
const float GLOW_FALLOFF = 1.45;
const float OPACITY = 0.65;

const float FADE_START = 0.35;
const float FADE_END = 0.85;

// ==========================================
// WAVE CONTROLS & DOWNWARD MOTION
// ==========================================
const float NOISE_SCALE = 0.90;
const float NOISE_DETAIL = 1.20;
const float NOISE_WARP = 2.20;
const float WARP_AMOUNT = 0.14;
const float LOOP_DISTANCE = 4.0;

// ==========================================
// SIMPLEX NOISE
// ==========================================
float3 mod289(float3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
float2 mod289(float2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
float3 permute(float3 x) { return mod289(((x * 34.0) + 1.0) * x); }

float snoise(float2 v) {
    const float4 C = float4(
        0.211324865405187,
        0.366025403784439,
        -0.577350269189626,
        0.024390243902439
    );

    float2 i = floor(v + dot(v, C.yy));
    float2 x0 = v - i + dot(i, C.xx);
    float2 i1 = (x0.x > x0.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);

    float4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = mod289(i);

    float3 p = permute(
        permute(i.y + float3(0.0, i1.y, 1.0))
        + i.x + float3(0.0, i1.x, 1.0)
    );

    float3 m = max(
        0.5 - float3(
            dot(x0, x0),
            dot(x12.xy, x12.xy),
            dot(x12.zw, x12.zw)
        ),
        0.0
    );

    m = m * m;
    m = m * m;

    float3 x = 2.0 * fract(p * C.www) - 1.0;
    float3 h = abs(x) - 0.5;
    float3 ox = floor(x + 0.5);
    float3 a0 = x - ox;

    m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);

    float3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.yz = a0.yz * x12.xz + h.yz * x12.yw;

    return 130.0 * dot(m, g);
}

// ==========================================
// DOMAIN WARPING (Seamless Loop)
// ==========================================
float2 warpedNoise(float2 uv, float t) {
    float phase = fract(t / LOOP_DISTANCE);
    float blend = phase * phase * (3.0 - 2.0 * phase);

    // Y-axis phase offset creates seamless downward flow
    float offsetA = -phase * LOOP_DISTANCE;
    float offsetB = (1.0 - phase) * LOOP_DISTANCE;

    float2 qA = float2(
        snoise(uv * NOISE_SCALE + float2(0.0, offsetA)),
        snoise(uv * NOISE_SCALE + float2(5.2, 1.3 + offsetA))
    );
    float2 qB = float2(
        snoise(uv * NOISE_SCALE + float2(0.0, offsetB)),
        snoise(uv * NOISE_SCALE + float2(5.2, 1.3 + offsetB))
    );

    float2 rA = float2(
        snoise(uv * NOISE_DETAIL + NOISE_WARP * qA + float2(1.7, 9.2 + offsetA * 0.7)),
        snoise(uv * NOISE_DETAIL + NOISE_WARP * qA + float2(8.3, 2.8 + offsetA * 0.6))
    );
    float2 rB = float2(
        snoise(uv * NOISE_DETAIL + NOISE_WARP * qB + float2(1.7, 9.2 + offsetB * 0.7)),
        snoise(uv * NOISE_DETAIL + NOISE_WARP * qB + float2(8.3, 2.8 + offsetB * 0.6))
    );

    return mix(rA, rB, blend);
}

// ==========================================
// MAIN SHADER
// ==========================================
half4 main(float2 fragCoord) {
    float2 safeRes = max(resolution, float2(1.0));
    float2 uv = fragCoord / safeRes;

    // Distortion vector
    float2 warp = warpedNoise(uv, time);

    // Warped glow dome coordinates
    float2 domeUv = (uv - GLOW_CENTER) + warp * WARP_AMOUNT;

    // Broad soft elliptical Gaussian falloff
    float d = length(domeUv * float2(GLOW_WIDTH, GLOW_HEIGHT));
    float edge = exp(-GLOW_FALLOFF * d * d) * OPACITY;

    // Bottom edge fade-out (edge0 < edge1 para evitar UB no compilador SPIR-V/AdrenoVK)
    float bottomFade = 1.0 - smoothstep(FADE_START, FADE_END, uv.y);

    // Dithering
    float dither = (fract(dot(fragCoord, float2(0.7548776662, 0.5698402909))) - 0.5) / 255.0;

    float rawAlpha = edge * bottomFade;
    float alpha = clamp(rawAlpha + (rawAlpha > 0.01 ? dither : 0.0), 0.0, 1.0);

    float3 color;
    if (hasAvatar > 0.5) {
        float2 sampleUv = clamp((domeUv * 0.85) + 0.5, 0.0, 1.0);
        color = float3(avatarTex.eval(sampleUv * safeRes).rgb) + dither;
    } else {
        color = float3(baseColor.rgb);
    }

    return half4(float4(color * alpha, alpha));
}
"""

@Composable
fun AvatarBackdropGlow(
    accentColor: Color,
    avatarBitmap: Bitmap? = null,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslBackdropGlow(
            accentColor = accentColor,
            avatarBitmap = avatarBitmap,
            isPaused = isPaused,
            modifier = modifier,
        )
    } else {
        FallbackBackdropGlow(
            accentColor = accentColor,
            modifier = modifier,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslBackdropGlow(
    accentColor: Color,
    avatarBitmap: Bitmap?,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
) {
    val currentTimeState = rememberSaveable { mutableFloatStateOf(0f) }
    val animationsDisabled = LocalAnimationsDisabled.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner, isPaused, animationsDisabled) {
        if (isPaused || animationsDisabled) return@LaunchedEffect

        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = System.nanoTime()
            while (isActive) {
                delay(33L)
                val nowNanos = System.nanoTime()
                val deltaMs = ((nowNanos - lastNanos) / 1_000_000f).coerceIn(0f, 250f)
                lastNanos = nowNanos
                currentTimeState.floatValue = (currentTimeState.floatValue + deltaMs * GLOW_SPEED) % GLOW_LOOP_DISTANCE
            }
        }
    }

    // Compilação AGSL pode falhar em drivers específicos: cai no gradiente sem crash.
    // Falha lembrada no processo: não recompila um código que o Android já recusou.
    val shader = remember { re.muwmix.yuma.ui.player.ambient.createAgslShaderOrNull(AVATAR_WARP_SHADER) as? RuntimeShader }
    if (shader == null) {
        FallbackBackdropGlow(accentColor = accentColor, modifier = modifier)
        return
    }
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val bitmapShader = remember(avatarBitmap) {
        avatarBitmap?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }
    // O uniform `avatarTex` precisa estar sempre vinculado, mesmo sem avatar.
    val emptyInputShader = remember {
        BitmapShader(
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP,
        )
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    val matrix = remember { Matrix() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp + statusBarHeight)
    ) {
        if (size.width < 1f || size.height < 1f) return@Canvas
        val configured = runCatching {
            shader.setFloatUniform("resolution", size.width, size.height)
            shader.setFloatUniform("time", currentTimeState.floatValue)
            shader.setColorUniform(
                "baseColor",
                android.graphics.Color.valueOf(
                    accentColor.red,
                    accentColor.green,
                    accentColor.blue,
                    1.0f
                )
            )

            if (bitmapShader != null && avatarBitmap != null && avatarBitmap.width > 0 && avatarBitmap.height > 0) {
                matrix.setScale(
                    size.width / avatarBitmap.width.toFloat(),
                    size.height / avatarBitmap.height.toFloat()
                )
                bitmapShader.setLocalMatrix(matrix)

                shader.setFloatUniform("hasAvatar", 1.0f)
                shader.setInputShader("avatarTex", bitmapShader)
            } else {
                shader.setFloatUniform("hasAvatar", 0.0f)
                shader.setInputShader("avatarTex", emptyInputShader)
            }
        }.isSuccess

        if (configured) drawRect(brush = brush)
    }
}

@Composable
private fun FallbackBackdropGlow(
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colorStops = remember(accentColor) {
        val f = 2.6f
        Array(6) { i ->
            val l = i / 5.0f
            val alpha = if (i == 5) 0f else exp((-f * l * l).toDouble()).toFloat() * 0.62f
            l to accentColor.copy(alpha = alpha)
        }
    }

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp + statusBarHeight)
    ) {
        drawRect(
            brush = Brush.radialGradient(
                colorStops = colorStops,
                center = Offset(size.width / 2f, size.height * 0.28f),
                radius = size.width * 0.65f
            )
        )
    }
}
