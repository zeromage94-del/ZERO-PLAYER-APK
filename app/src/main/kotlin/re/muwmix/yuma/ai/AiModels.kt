/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ai

import androidx.compose.runtime.Immutable

@Immutable
data class AiModelOption(
    val id: String,
    val displayName: String,
)

/** Serviços de IA aceitos. O Gemini, quando tem chave, é usado antes do OpenRouter por responder mais rápido. */
enum class AiProvider(
    val label: String,
) {
    GEMINI("Gemini"),
    OPENROUTER("OpenRouter"),
    ;

    companion object {
        /** Serviço dono da chave pelo formato dela, ou null se não der para saber. */
        fun ofKey(apiKey: String): AiProvider? {
            val key = apiKey.trim()
            return when {
                key.startsWith("sk-or-") -> OPENROUTER
                key.startsWith("AIza") || key.startsWith("AQ.") -> GEMINI
                else -> null
            }
        }
    }
}

/** [FAST] para traduzir (o que importa é a espera); [SMART] para escolher músicas (o que importa é o repertório). */
enum class AiTask {
    FAST,
    SMART,
}

@Immutable
data class AiServiceConfig(
    val apiKey: String,
    val model: String,
    val provider: AiProvider = AiProvider.OPENROUTER,
    /** Outro serviço com chave salva, usado quando o principal está lotado ou fora do ar. */
    val backup: AiServiceConfig? = null,
) {
    val canCallApi: Boolean
        get() = apiKey.isNotBlank()
}
