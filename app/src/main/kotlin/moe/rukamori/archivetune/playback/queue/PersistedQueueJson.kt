package moe.rukamori.archivetune.playback.queue

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.PersistQueue
import moe.rukamori.archivetune.models.QueueData
import moe.rukamori.archivetune.models.QueueType
import java.time.LocalDateTime

/**
 * Versioned JSON wire format for the persisted playback queue (`queue_v2.json`).
 *
 * Replaces Java serialization of [PersistQueue] (`queue.bin`), which broke across Release
 * builds because R8 renamed classes such as [MediaMetadata]. The DTOs below are stable
 * field-by-field mirrors, decoupled from the domain/Room classes.
 */
internal object PersistedQueueCodec {
    const val VERSION = 2

    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

    fun encode(queue: PersistQueue): String = json.encodeToString(PersistedQueueJson.serializer(), queue.toJson())

    /** Returns null when the payload is not a supported queue document. */
    fun decode(text: String): PersistQueue? {
        val document = json.decodeFromString(PersistedQueueJson.serializer(), text)
        if (document.version < 1 || document.version > VERSION) return null
        return document.toModel()
    }

    private fun PersistQueue.toJson() =
        PersistedQueueJson(
            version = VERSION,
            title = title,
            items = items.map { it.toJson() },
            mediaItemIndex = mediaItemIndex,
            position = position,
            queueType = queueType.toJsonName(),
            queueData = queueData?.toJson(),
        )

    private fun PersistedQueueJson.toModel() =
        PersistQueue(
            title = title,
            items = items.map { it.toModel() },
            mediaItemIndex = mediaItemIndex,
            position = position,
            queueType = queueTypeFromJson(queueType),
            queueData = queueData?.toModel(),
        )

    private fun MediaMetadata.toJson() =
        MediaMetadataJson(
            id = id,
            title = title,
            artists = artists.map { ArtistJson(id = it.id, name = it.name, thumbnailUrl = it.thumbnailUrl) },
            duration = duration,
            thumbnailUrl = thumbnailUrl,
            album = album?.let { AlbumJson(id = it.id, title = it.title) },
            setVideoId = setVideoId,
            spotifyTrackId = spotifyTrackId,
            isrc = isrc,
            explicit = explicit,
            liked = liked,
            likedDate = likedDate?.toString(),
            inLibrary = inLibrary?.toString(),
            isMusicVideo = isMusicVideo,
        )

    private fun MediaMetadataJson.toModel() =
        MediaMetadata(
            id = id,
            title = title,
            artists = artists.map { MediaMetadata.Artist(id = it.id, name = it.name, thumbnailUrl = it.thumbnailUrl) },
            duration = duration,
            thumbnailUrl = thumbnailUrl,
            album = album?.let { MediaMetadata.Album(id = it.id, title = it.title) },
            setVideoId = setVideoId,
            spotifyTrackId = spotifyTrackId,
            isrc = isrc,
            explicit = explicit,
            liked = liked,
            likedDate = likedDate.toLocalDateTimeOrNull(),
            inLibrary = inLibrary.toLocalDateTimeOrNull(),
            isMusicVideo = isMusicVideo,
        )

    private fun QueueData.toJson(): QueueDataJson =
        when (this) {
            is QueueData.YouTubeData ->
                QueueDataJson.YouTube(
                    videoId = videoId,
                    playlistId = playlistId,
                    endpointParams = endpointParams,
                    followAutomixPreview = followAutomixPreview,
                )
            is QueueData.YouTubeAlbumRadioData ->
                QueueDataJson.YouTubeAlbumRadio(
                    playlistId = playlistId,
                    albumSongCount = albumSongCount,
                    continuation = continuation,
                    firstTimeLoaded = firstTimeLoaded,
                )
            is QueueData.LocalAlbumRadioData ->
                QueueDataJson.LocalAlbumRadio(
                    albumId = albumId,
                    startIndex = startIndex,
                    playlistId = playlistId,
                    continuation = continuation,
                    firstTimeLoaded = firstTimeLoaded,
                )
        }

    private fun QueueDataJson.toModel(): QueueData =
        when (this) {
            is QueueDataJson.YouTube ->
                QueueData.YouTubeData(
                    videoId = videoId,
                    playlistId = playlistId,
                    endpointParams = endpointParams,
                    followAutomixPreview = followAutomixPreview,
                )
            is QueueDataJson.YouTubeAlbumRadio ->
                QueueData.YouTubeAlbumRadioData(
                    playlistId = playlistId,
                    albumSongCount = albumSongCount,
                    continuation = continuation,
                    firstTimeLoaded = firstTimeLoaded,
                )
            is QueueDataJson.LocalAlbumRadio ->
                QueueData.LocalAlbumRadioData(
                    albumId = albumId,
                    startIndex = startIndex,
                    playlistId = playlistId,
                    continuation = continuation,
                    firstTimeLoaded = firstTimeLoaded,
                )
        }

    // Type checks (not equality): Java-deserialized legacy queues hold fresh copies of these
    // objects, so `==` against the canonical instances would not match.
    private fun QueueType.toJsonName(): String =
        when (this) {
            is QueueType.LIST -> "list"
            is QueueType.YOUTUBE -> "youtube"
            is QueueType.YOUTUBE_ALBUM_RADIO -> "youtube_album_radio"
            is QueueType.LOCAL_ALBUM_RADIO -> "local_album_radio"
        }

    private fun queueTypeFromJson(name: String): QueueType =
        when (name) {
            "youtube" -> QueueType.YOUTUBE
            "youtube_album_radio" -> QueueType.YOUTUBE_ALBUM_RADIO
            "local_album_radio" -> QueueType.LOCAL_ALBUM_RADIO
            else -> QueueType.LIST
        }

    private fun String?.toLocalDateTimeOrNull(): LocalDateTime? =
        this?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
}

@Serializable
internal data class PersistedQueueJson(
    val version: Int,
    val title: String? = null,
    val items: List<MediaMetadataJson>,
    val mediaItemIndex: Int,
    val position: Long,
    val queueType: String = "list",
    val queueData: QueueDataJson? = null,
)

@Serializable
internal data class MediaMetadataJson(
    val id: String,
    val title: String,
    val artists: List<ArtistJson> = emptyList(),
    val duration: Int,
    val thumbnailUrl: String? = null,
    val album: AlbumJson? = null,
    val setVideoId: String? = null,
    val spotifyTrackId: String? = null,
    val isrc: String? = null,
    val explicit: Boolean = false,
    val liked: Boolean = false,
    val likedDate: String? = null,
    val inLibrary: String? = null,
    val isMusicVideo: Boolean = false,
)

@Serializable
internal data class ArtistJson(
    val id: String? = null,
    val name: String,
    val thumbnailUrl: String? = null,
)

@Serializable
internal data class AlbumJson(
    val id: String,
    val title: String,
)

@Serializable
internal sealed class QueueDataJson {
    @Serializable
    @SerialName("youtube")
    data class YouTube(
        val videoId: String? = null,
        val playlistId: String? = null,
        val endpointParams: String? = null,
        val followAutomixPreview: Boolean = false,
    ) : QueueDataJson()

    @Serializable
    @SerialName("youtube_album_radio")
    data class YouTubeAlbumRadio(
        val playlistId: String,
        val albumSongCount: Int = 0,
        val continuation: String? = null,
        val firstTimeLoaded: Boolean = false,
    ) : QueueDataJson()

    @Serializable
    @SerialName("local_album_radio")
    data class LocalAlbumRadio(
        val albumId: String,
        val startIndex: Int = 0,
        val playlistId: String? = null,
        val continuation: String? = null,
        val firstTimeLoaded: Boolean = false,
    ) : QueueDataJson()
}
