package re.muwmix.yuma.download

/**
 * Opções do seletor "Baixar playlist completa" (Spotify e YouTube Music).
 *
 * Duas opções aparecem sempre: FLAC (Qobuz / Comunidade) e YouTube Music (Opus/AAC).
 * Sem Qobuz/Comunidade configurado, a opção FLAC fica visível porém desabilitada; a opção do
 * YouTube Music fica sempre visível e selecionável.
 */
object PlaylistDownloadFormatOptions {
    data class Option(
        val format: PlaylistDownloadFormat,
        val enabled: Boolean,
    )

    /** Ordem fixa de exibição. */
    val DISPLAY_ORDER: List<PlaylistDownloadFormat> =
        listOf(PlaylistDownloadFormat.FLAC, PlaylistDownloadFormat.YOUTUBE)

    fun options(canDownloadQobuz: Boolean): List<Option> =
        DISPLAY_ORDER.map { format -> Option(format, isEnabled(format, canDownloadQobuz)) }

    fun isEnabled(format: PlaylistDownloadFormat, canDownloadQobuz: Boolean): Boolean =
        when (format) {
            PlaylistDownloadFormat.FLAC -> canDownloadQobuz
            PlaylistDownloadFormat.MP3_320 -> false
            PlaylistDownloadFormat.YOUTUBE -> true
        }

    /**
     * Seleção inicial: preserva a última escolha (inclusive YouTube Music). Se a escolha anterior
     * era MP3 320 (removido) ou FLAC sem Qobuz/Comunidade disponível, cai em FLAC/YouTube.
     */
    fun initialSelection(initialFormat: PlaylistDownloadFormat, canDownloadQobuz: Boolean): PlaylistDownloadFormat =
        when {
            initialFormat == PlaylistDownloadFormat.MP3_320 ->
                if (canDownloadQobuz) PlaylistDownloadFormat.FLAC else PlaylistDownloadFormat.YOUTUBE
            isEnabled(initialFormat, canDownloadQobuz) -> initialFormat
            else -> PlaylistDownloadFormat.YOUTUBE
        }

    /** Formato salvo nas preferências; MP3_320 antigo ou nome inválido cai no padrão (FLAC com Qobuz, YouTube sem). */
    fun fromSavedName(savedName: String?, canDownloadQobuz: Boolean): PlaylistDownloadFormat {
        val saved = savedName
            ?.let { name -> PlaylistDownloadFormat.entries.firstOrNull { it.name == name } }
            ?.takeUnless { it == PlaylistDownloadFormat.MP3_320 }
        return saved ?: if (canDownloadQobuz) PlaylistDownloadFormat.FLAC else PlaylistDownloadFormat.YOUTUBE
    }
}
