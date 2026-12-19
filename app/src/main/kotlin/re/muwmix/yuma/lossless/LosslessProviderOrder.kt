package re.muwmix.yuma.lossless

import android.content.Context
import re.muwmix.yuma.constants.LosslessProviderOrderKey
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync

/** Ordem das fontes lossless escolhida pelo usuário (Qobuz e complementos). */
suspend fun losslessProviderOrder(context: Context): List<String> {
    val raw = context.dataStore.getAsync(LosslessProviderOrderKey, "qbdlx")
    return raw.split(",").map { it.trim() }.filter { it.isNotBlank() && it != "monochrome" }
        .ifEmpty { listOf("qbdlx") }
}
