package re.muwmix.yuma.lossless

import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.flaccore.streaming.FlacStreamRegistry
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.playback.resolvers.LosslessStreamResolver
import re.muwmix.yuma.playback.resolvers.StreamUrl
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

    override fun clearNegativeCache() {
        registry.clearMissCache()
    }

    private suspend fun resolveInternal(song: Song, formatId: Int, forDownload: Boolean): StreamUrl? {
        val flacUrl = registry.resolve(song.toTrackQuery(), formatId, forDownload) ?: return null
        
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
            contentLengthBytes = flacUrl.contentLengthBytes,
        )
    }
}

internal fun Song.toTrackQuery(): TrackQuery =
    TrackQuery(
        artist = artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", "),
        title = title,
        album = album?.title ?: song.albumName?.takeIf { it.isNotBlank() },
        isrc = song.isrc?.takeIf { it.isNotBlank() },
        // Duração desconhecida (0/-1) vira null: não penaliza o matcher com drift falso.
        durationMs = song.duration.takeIf { it > 0 }?.times(1000L),
        explicit = song.explicit,
    )
