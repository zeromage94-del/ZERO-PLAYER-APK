package re.muwmix.yuma.playback.resolvers

import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.flaccore.streaming.FlacTrackInfo

data class StreamUrl(
    val url: String,
    val expiresAtMs: Long,
    val codec: String? = null,
    val bitsPerSample: Int? = null,
    val sampleRateHz: Int? = null,
    val bitrateKbps: Int? = null,
    val coverArtUrl: String? = null,
    val origin: String,
    val trackInfo: FlacTrackInfo? = null,
    val contentLengthBytes: Long? = null,
)

interface LosslessStreamResolver {
    suspend fun resolve(song: Song, quality: FlacQuality): StreamUrl?

    /** Pede um format_id específico do Qobuz (ex.: 5 = MP3 320). null = a fonte não oferece. */
    suspend fun resolveFormat(song: Song, formatId: Int): StreamUrl? = null

    /** Caminho de download (faixa ou playlist): respeita o rate limiter da fonte. */
    suspend fun resolveForDownload(song: Song, quality: FlacQuality): StreamUrl? = resolve(song, quality)

    /** Caminho de download com format_id explícito (ex.: 5 = MP3 320): respeita o rate limiter. */
    suspend fun resolveFormatForDownload(song: Song, formatId: Int): StreamUrl? = resolveFormat(song, formatId)

    /** Limpa o cache negativo de streaming quando provedores ou qualidade mudam. */
    fun clearNegativeCache() {}
}
