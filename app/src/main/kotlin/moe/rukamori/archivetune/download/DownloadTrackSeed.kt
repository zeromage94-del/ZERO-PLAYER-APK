package moe.rukamori.archivetune.download

import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.spotify.models.SpotifyTrack

/**
 * Uma faixa de playlist/álbum a baixar, de qualquer origem. O mesmo fluxo (FLAC Qobuz, MP3 320
 * Qobuz ou YouTube Music Opus/AAC) atende Spotify e YouTube Music.
 */
sealed interface DownloadTrackSeed {
    /** Chave de deduplicação dentro do pedido. */
    val key: String

    /** Faixa do Spotify: ainda precisa ser identificada (ISRC/título/duração) antes de baixar. */
    data class Spotify(val track: SpotifyTrack) : DownloadTrackSeed {
        override val key: String get() = "spotify:${track.id}"
    }

    /** Faixa já identificada (YouTube Music, biblioteca): o id é o videoId do YouTube. */
    data class Resolved(
        val metadata: MediaMetadata,
        val trackNumber: Int? = null,
    ) : DownloadTrackSeed {
        override val key: String get() = metadata.id
    }

    companion object {
        fun of(track: SpotifyTrack): DownloadTrackSeed = Spotify(track)

        fun of(song: SongItem, trackNumber: Int? = null): DownloadTrackSeed = Resolved(song.toMediaMetadata(), trackNumber)

        fun of(song: Song, trackNumber: Int? = null): DownloadTrackSeed = Resolved(song.toMediaMetadata(), trackNumber)
    }
}
