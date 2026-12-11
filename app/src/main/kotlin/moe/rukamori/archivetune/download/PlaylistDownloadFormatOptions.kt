package moe.rukamori.archivetune.download

/**
 * Opções do seletor "Baixar playlist completa" (Spotify e YouTube Music).
 *
 * As TRÊS opções aparecem sempre: FLAC (Qobuz), MP3 320 (Qobuz) e YouTube Music (Opus/AAC).
 * Sem conta Qobuz configurada, as duas do Qobuz ficam visíveis porém desabilitadas; a opção do
 * YouTube Music fica sempre visível e selecionável, com ou sem Qobuz.
 */
object PlaylistDownloadFormatOptions {
    data class Option(
        val format: PlaylistDownloadFormat,
        val enabled: Boolean,
    )

    /** Ordem fixa de exibição. */
    val DISPLAY_ORDER: List<PlaylistDownloadFormat> =
        listOf(PlaylistDownloadFormat.FLAC, PlaylistDownloadFormat.MP3_320, PlaylistDownloadFormat.YOUTUBE)

    fun options(canDownloadQobuz: Boolean): List<Option> =
        DISPLAY_ORDER.map { format -> Option(format, isEnabled(format, canDownloadQobuz)) }

    fun isEnabled(format: PlaylistDownloadFormat, canDownloadQobuz: Boolean): Boolean =
        when (format) {
            PlaylistDownloadFormat.FLAC, PlaylistDownloadFormat.MP3_320 -> canDownloadQobuz
            PlaylistDownloadFormat.YOUTUBE -> true
        }

    /**
     * Seleção inicial: preserva a última escolha (inclusive YouTube Music). Só troca para o YouTube
     * quando a escolha anterior era do Qobuz e o Qobuz não está disponível agora.
     */
    fun initialSelection(initialFormat: PlaylistDownloadFormat, canDownloadQobuz: Boolean): PlaylistDownloadFormat =
        if (isEnabled(initialFormat, canDownloadQobuz)) initialFormat else PlaylistDownloadFormat.YOUTUBE

    /** Formato salvo nas preferências; nome inválido cai no padrão (FLAC com Qobuz, YouTube sem). */
    fun fromSavedName(savedName: String?, canDownloadQobuz: Boolean): PlaylistDownloadFormat {
        val saved = savedName?.let { name -> PlaylistDownloadFormat.entries.firstOrNull { it.name == name } }
        return saved ?: if (canDownloadQobuz) PlaylistDownloadFormat.FLAC else PlaylistDownloadFormat.YOUTUBE
    }
}
