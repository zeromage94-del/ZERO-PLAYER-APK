package re.muwmix.yuma.lossless

import android.content.Context
import re.muwmix.yuma.constants.LosslessProviderOrderKey
import re.muwmix.yuma.flaccore.community.CommunityStreamResolver
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync

/** Ordem das fontes lossless escolhida pelo usuário (Qobuz conta própria e provedores comunitários). */
suspend fun losslessProviderOrder(context: Context): List<String> {
    val defaults = listOf("qbdlx", CommunityStreamResolver.PROVIDER_ID)
    val raw = context.dataStore.getAsync(LosslessProviderOrderKey, defaults.joinToString(","))
    val parsed = raw.split(",").map { it.trim() }.filter { it in defaults }.distinct()
    return (parsed + defaults.filterNot { it in parsed }).ifEmpty { defaults }
}
