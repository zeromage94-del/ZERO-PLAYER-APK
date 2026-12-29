package re.muwmix.yuma.flaccore.streaming

data class FlacStreamUrl(
    val url: String,
    val expiresAtMs: Long,
    val codec: String? = null,
    val bitsPerSample: Int? = null,
    val sampleRateHz: Int? = null,
    val bitrateKbps: Int? = null,
    val coverArtUrl: String? = null,
    val origin: String,
    val trackInfo: FlacTrackInfo? = null,
    /** Tamanho total já confirmado em probe Range 206 (evita HEAD extra no download). */
    val contentLengthBytes: Long? = null,
)

/** O que o catálogo da fonte diz da faixa escolhida, para as etiquetas do arquivo baixado. */
data class FlacTrackInfo(
    val album: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val releaseDate: String? = null,
    val genre: String? = null,
    val isrc: String? = null,
)
