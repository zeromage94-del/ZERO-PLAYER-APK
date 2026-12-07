package moe.rukamori.archivetune.lossless

import android.content.Context
import moe.rukamori.archivetune.constants.LosslessProviderOrderKey
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync

/** Ordem das fontes lossless escolhida pelo usuário (Qobuz e complementos). */
suspend fun losslessProviderOrder(context: Context): List<String> {
    val raw = context.dataStore.getAsync(LosslessProviderOrderKey, "qbdlx")
    return raw.split(",").map { it.trim() }.filter { it.isNotBlank() && it != "monochrome" }
        .ifEmpty { listOf("qbdlx") }
}
