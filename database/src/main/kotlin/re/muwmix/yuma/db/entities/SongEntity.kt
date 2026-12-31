/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import re.muwmix.yuma.constants.LikeSource
import java.time.LocalDateTime

@Immutable
@Entity(
    tableName = "song",
    indices = [
        Index(
            value = ["albumId"],
        ),
        Index(value = ["isrc"]),
        Index(value = ["liked"]),
        Index(value = ["inLibrary"]),
        Index(value = ["dateDownload"]),
        Index(value = ["isLocal"]),
        Index(value = ["likedYtm"]),
        Index(value = ["likedSpotify"]),
    ],
)
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val duration: Int = -1, // in seconds
    val thumbnailUrl: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    @ColumnInfo(defaultValue = "0")
    val explicit: Boolean = false,
    val year: Int? = null,
    val date: LocalDateTime? = null, // ID3 tag property
    val dateModified: LocalDateTime? = null, // file property
    val liked: Boolean = false,
    val likedDate: LocalDateTime? = null,
    val totalPlayTime: Long = 0, // in milliseconds
    val inLibrary: LocalDateTime? = null,
    val dateDownload: LocalDateTime? = null,
    @ColumnInfo(name = "isLocal", defaultValue = "0")
    val isLocal: Boolean = false,
    val isrc: String? = null,
    @ColumnInfo(defaultValue = "0")
    val likedYtm: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val likedSpotify: Boolean = false,
) {
    fun localToggleLike(source: LikeSource = LikeSource.YTM): SongEntity {
        val wasLiked =
            when (source) {
                LikeSource.YTM -> likedYtm || liked
                LikeSource.SPOTIFY -> likedSpotify || liked
            }
        if (wasLiked) {
            // Descurtir explícito: a faixa deixa de estar curtida em qualquer origem.
            // Antes, curtida nas duas origens continuava "liked" após descurtir em uma delas.
            return copy(
                liked = false,
                likedYtm = false,
                likedSpotify = false,
                likedDate = null,
            )
        }
        return copy(
            likedYtm = likedYtm || source == LikeSource.YTM,
            likedSpotify = likedSpotify || source == LikeSource.SPOTIFY,
            liked = true,
            likedDate = likedDate ?: LocalDateTime.now(),
            inLibrary = inLibrary ?: LocalDateTime.now(),
        )
    }

    fun toggleLibrary() =
        copy(
            liked = if (inLibrary == null) liked else false,
            likedYtm = if (inLibrary == null) likedYtm else false,
            likedSpotify = if (inLibrary == null) likedSpotify else false,
            inLibrary = if (inLibrary == null) LocalDateTime.now() else null,
            likedDate = if (inLibrary == null) likedDate else null,
        )
}
