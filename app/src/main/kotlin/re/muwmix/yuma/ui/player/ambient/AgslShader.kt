/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.ambient

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi

/**
 * Compila o AGSL; devolve null se o Android recusar o código (o chamador usa fallback). O driver da GPU só
 * compila depois, na render thread, e esse erro não chega aqui: use poucos shaders e nunca crie um num gesto.
 */
@RequiresApi(33)
internal fun createAgslShaderOrNull(source: String): Any? {
    // Um código recusado uma vez é recusado sempre: não recompila (nem loga) a cada tela/recomposição.
    if (source in failedAgslSources) return null
    return runCatching { RuntimeShader(source) }
        .onFailure {
            failedAgslSources += source
            timber.log.Timber.w(it, "AGSL shader compilation failed; using the Brush fallback from now on")
        }.getOrNull()
}

/** Códigos AGSL que o Android já recusou neste processo. */
private val failedAgslSources: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

@RequiresApi(33)
internal fun Any.setAgslUniform(name: String, value: Float) {
    (this as RuntimeShader).setFloatUniform(name, value)
}

@RequiresApi(33)
internal fun Any.setAgslUniform(name: String, first: Float, second: Float) {
    (this as RuntimeShader).setFloatUniform(name, first, second)
}

@RequiresApi(33)
internal fun Any.setAgslUniform(name: String, first: Float, second: Float, third: Float) {
    (this as RuntimeShader).setFloatUniform(name, first, second, third)
}

@RequiresApi(33)
internal fun Any.setAgslColorUniform(name: String, color: Int) {
    (this as RuntimeShader).setColorUniform(name, color)
}

@RequiresApi(33)
internal fun Any.setAgslInputShader(name: String, input: android.graphics.Shader) {
    (this as RuntimeShader).setInputShader(name, input)
}

@RequiresApi(33)
internal fun Any.asAgslPaintShader(): android.graphics.Shader = this as RuntimeShader

@RequiresApi(33)
internal fun agslRenderEffect(shader: Any, inputName: String): RenderEffect =
    RenderEffect.createRuntimeShaderEffect(shader as RuntimeShader, inputName)
