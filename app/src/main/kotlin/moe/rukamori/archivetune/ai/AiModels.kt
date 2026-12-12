/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import androidx.compose.runtime.Immutable

@Immutable
data class AiModelOption(
    val id: String,
    val displayName: String,
)

@Immutable
data class AiServiceConfig(
    val apiKey: String,
    val model: String,
) {
    val canCallApi: Boolean
        get() = apiKey.isNotBlank()
}
