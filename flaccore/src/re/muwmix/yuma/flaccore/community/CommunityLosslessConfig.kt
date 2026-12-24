package re.muwmix.yuma.flaccore.community

/**
 * Backends comunitários sem necessidade de conta própria, portados de:
 * - MuSicX (Monokenny, TrypT HiFi, Squid, Jumo)
 * - Echo Music lossless-extension (Qobuz-DL Community, Monochrome, Instable, Servidor Custom)
 */
enum class CommunityBackend(
    val id: String,
    val displayName: String,
    val originProject: String,
    val defaultBaseUrl: String,
) {
    AUTO("auto", "Automático (Failover)", "Monochrome + Custom", ""),
    MONOCHROME("monochrome", "Monochrome", "YumaPlayer / Echo", "https://apiv2.monochrome.st/default"),
    CUSTOM("custom", "Servidores Custom (Relay/Echo/Qobuz-DL)", "Multi-URL", ""),
    JUMO("jumo", "Jumo (Legado)", "MuSicX", "https://jumo-dl.pages.dev"),
    QOBUZ_DL("qobuzdl", "Qobuz-DL (Legado)", "Echo Music", "https://qobuz-dll.foreyou.workers.dev"),
    INSTABLE("instable", "Instable (Legado)", "Echo Music", "https://instable.arcod.xyz"),
    MONOKENNY("monokenny", "Monokenny BR (Legado)", "MuSicX", "https://qobuz.kennyy.com.br"),
    TRYPT("trypt", "TrypT HiFi (Legado)", "MuSicX", "https://trypt-hifi-dl-456461932686.us-west1.run.app"),
    SQUID("squid", "Squid (Legado)", "MuSicX", "https://qobuz.squid.wtf"),
    ;

    companion object {
        fun fromId(raw: String?): CommunityBackend =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: AUTO

        /** Ordem padrão de failover no modo AUTO para FLAC (prioriza servidores ativos verificados em produção). */
        val AUTO_FAILOVER_ORDER: List<CommunityBackend> = listOf(
            MONOCHROME,
            JUMO,
            QOBUZ_DL,
            INSTABLE,
            MONOKENNY,
            TRYPT,
            SQUID,
        )

        /** Ordem de failover no modo AUTO para MP3 320 kbps (pula Monochrome, que entrega apenas FLAC). */
        val AUTO_MP3_320_ORDER: List<CommunityBackend> = listOf(
            JUMO,
            QOBUZ_DL,
            INSTABLE,
            MONOKENNY,
            TRYPT,
            SQUID,
        )
    }
}

fun interface MonochromeWebCheck {
    suspend fun run(url: String, tokenField: String): String?
}

interface CommunityLosslessConfig {
    suspend fun losslessEnabled(): Boolean
    suspend fun enabled(): Boolean
    suspend fun selectedBackend(): CommunityBackend
    suspend fun region(): String
    suspend fun customServerUrl(): String
    suspend fun monochromeSessionToken(): String = ""
    suspend fun monochromeSessionExpiresSec(): Long = 0L
    suspend fun saveMonochromeSession(session: String, expiresSec: Long) {}
    suspend fun clearMonochromeSession() {}
}
