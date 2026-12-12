/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings.account

/** Estado consumido pela tela de Conta: só a cor extraída do avatar (dados da conta vêm do AccountSettings). */
data class AccountUiState(
    val extractedColorHex: String? = null,
    val isExtractingColor: Boolean = false,
)
