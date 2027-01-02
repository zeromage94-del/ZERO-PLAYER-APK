package re.muwmix.yuma.flaccore.community

/**
 * Backends comunitários lossless ativos sem necessidade de conta própria:
 * - Monochrome (API oficial api.jukebox.work com 3 fontes internas e sessão via verificação web)
 * - Servidores Custom (qobuz-rest-api, Relay v2, Echo lossless-extension ou Qobuz-DL próprio)
 */
enum class CommunityBackend(
    val id: String,
    val displayName: String,
    val originProject: String,
    val defaultBaseUrl: String,
) {
    AUTO("auto", "Automático (Failover)", "Monochrome + Custom", ""),
    MONOCHROME("monochrome", "Monochrome", "YumaPlayer / Echo", "https://api.jukebox.work"),
    CUSTOM("custom", "Servidores Custom (qobuz-rest-api/Relay/Echo/Qobuz-DL)", "Multi-URL", ""),
    ;

    companion object {
        fun fromId(raw: String?): CommunityBackend =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: AUTO

        /** Ordem padrão de failover no modo AUTO para FLAC. */
        val AUTO_FAILOVER_ORDER: List<CommunityBackend> = listOf(
            MONOCHROME,
        )
    }
}

fun interface MonochromeWebCheck {
    suspend fun run(url: String, tokenField: String): String?

    /** false = não dá para abrir a verificação agora (app fora da tela). */
    fun canAsk(): Boolean = true
}

interface CommunityLosslessConfig {
    suspend fun losslessEnabled(): Boolean
    suspend fun enabled(): Boolean
    suspend fun selectedBackend(): CommunityBackend
    suspend fun region(): String
    suspend fun customServerUrl(): String
    suspend fun customServerApiKey(): String = ""
    suspend fun monochromeSessionToken(): String = ""
    suspend fun monochromeSessionExpiresSec(): Long = 0L
    suspend fun saveMonochromeSession(session: String, expiresSec: Long) {}
    suspend fun clearMonochromeSession() {}
}
