package moe.rukamori.archivetune.playback.resolvers

import moe.rukamori.archivetune.db.entities.AlbumEntity
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.utils.isLocalMediaId

fun createTransientSongFromMedia(media: MediaMetadata): Song {
    val songEntity =
        SongEntity(
            id = media.id,
            title = media.title,
            duration = media.duration,
            thumbnailUrl = media.thumbnailUrl,
            albumId = media.album?.id,
            albumName = media.album?.title,
            explicit = media.explicit,
            isLocal = media.id.isLocalMediaId(),
            isrc = media.isrc,
        )

    val artists =
        media.artists.map { artist ->
            val artistId = artist.id
            ArtistEntity(
                id = artistId ?: "LA_unknown_${artist.name}",
                name = artist.name,
                thumbnailUrl = if (!artist.thumbnailUrl.isNullOrBlank()) artist.thumbnailUrl else media.thumbnailUrl,
                isLocal = artistId == null || artistId.isLocalMediaId(),
            )
        }

    val album =
        media.album?.let { alb ->
            AlbumEntity(
                id = alb.id,
                playlistId = null,
                title = alb.title,
                year = null,
                thumbnailUrl = media.thumbnailUrl,
                themeColor = null,
                songCount = 1,
                duration = media.duration,
                isLocal = media.id.isLocalMediaId(),
            )
        }

    return Song(
        song = songEntity,
        artists = artists,
        album = album,
        format = null,
    )
}
