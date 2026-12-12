package moe.rukamori.archivetune.lossless

import moe.rukamori.archivetune.constants.FlacQuality
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.flaccore.streaming.FlacStreamRegistry
import moe.rukamori.archivetune.flaccore.model.TrackQuery
import moe.rukamori.archivetune.playback.resolvers.LosslessStreamResolver
import moe.rukamori.archivetune.playback.resolvers.StreamUrl
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FlacCoreLosslessStreamResolver @Inject constructor(
    private val registry: FlacStreamRegistry
) : LosslessStreamResolver {
    override suspend fun resolve(song: Song, quality: FlacQuality): StreamUrl? = resolveFormat(song, quality.streamQuality)

    override suspend fun resolveFormat(song: Song, formatId: Int): StreamUrl? = resolveInternal(song, formatId, forDownload = false)

    override suspend fun resolveForDownload(song: Song, quality: FlacQuality): StreamUrl? =
        resolveInternal(song, quality.streamQuality, forDownload = true)

    override suspend fun resolveFormatForDownload(song: Song, formatId: Int): StreamUrl? =
        resolveInternal(song, formatId, forDownload = true)

    private suspend fun resolveInternal(song: Song, formatId: Int, forDownload: Boolean): StreamUrl? {
        val artistName = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
        val query = TrackQuery(
            artist = artistName,
            title = song.title,
            album = song.album?.title ?: song.song.albumName?.takeIf { it.isNotBlank() },
            isrc = song.song.isrc?.takeIf { it.isNotBlank() },
            // Duração desconhecida (0/-1) vira null: não penaliza o matcher com drift falso.
            durationMs = song.song.duration.takeIf { it > 0 }?.times(1000L),
            explicit = song.song.explicit
        )
        
        val flacUrl = registry.resolve(query, formatId, forDownload) ?: return null
        
        return StreamUrl(
            url = flacUrl.url,
            expiresAtMs = flacUrl.expiresAtMs,
            codec = flacUrl.codec,
            bitsPerSample = flacUrl.bitsPerSample,
            sampleRateHz = flacUrl.sampleRateHz,
            bitrateKbps = flacUrl.bitrateKbps,
            coverArtUrl = flacUrl.coverArtUrl,
            origin = flacUrl.origin,
            trackInfo = flacUrl.trackInfo,
        )
    }
}
