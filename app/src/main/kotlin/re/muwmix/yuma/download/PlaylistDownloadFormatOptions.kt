package re.muwmix.yuma.download

/**
 * Opções do seletor "Baixar playlist completa" (Spotify e YouTube Music).
 *
 * Três opções aparecem sempre: FLAC (Qobuz / Comunidade), Alta qualidade 320 kbps (Qobuz MP3 320 /
 * Monochrome `q=high` / Servidor próprio) e YouTube Music (Opus/AAC).
 * Sem Qobuz/Comunidade configurado, FLAC e 320 kbps ficam visíveis porém desabilitados; YouTube Music
 * fica sempre visível e selecionável.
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
            PlaylistDownloadFormat.FLAC -> canDownloadQobuz
            PlaylistDownloadFormat.MP3_320 -> canDownloadQobuz
            PlaylistDownloadFormat.YOUTUBE -> true
        }

    /**
     * Seleção inicial: preserva a última escolha (FLAC, 320 kbps ou YouTube Music) quando habilitada;
     * sem Qobuz/Comunidade disponível, cai em YouTube Music.
     */
    fun initialSelection(initialFormat: PlaylistDownloadFormat, canDownloadQobuz: Boolean): PlaylistDownloadFormat =
        if (isEnabled(initialFormat, canDownloadQobuz)) initialFormat else PlaylistDownloadFormat.YOUTUBE

    /** Formato salvo nas preferências; nome inválido cai no padrão (FLAC com fonte configurada, YouTube sem). */
    fun fromSavedName(savedName: String?, canDownloadQobuz: Boolean): PlaylistDownloadFormat {
        val saved = savedName
            ?.let { name -> PlaylistDownloadFormat.entries.firstOrNull { it.name == name } }
            ?.takeIf { isEnabled(it, canDownloadQobuz) }
        return saved ?: if (canDownloadQobuz) PlaylistDownloadFormat.FLAC else PlaylistDownloadFormat.YOUTUBE
    }
}
