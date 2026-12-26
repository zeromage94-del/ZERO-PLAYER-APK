package re.muwmix.yuma.library

import androidx.annotation.StringRes
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import java.time.LocalDateTime

enum class SmartPlaylistPreset(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val title: String,
    val subtitle: String,
) {
    HI_RES(
        id = "hires",
        titleRes = R.string.smart_playlist_hires_title,
        subtitleRes = R.string.smart_playlist_hires_subtitle,
        title = "Hi-Res Lossless",
        subtitle = "Real 24-bit or >48 kHz FLAC",
    ),
    FLAC_OFFLINE(
        id = "flac_offline",
        titleRes = R.string.smart_playlist_flac_offline_title,
        subtitleRes = R.string.smart_playlist_flac_offline_subtitle,
        title = "FLAC Offline",
        subtitle = "Lossless tracks available on device",
    ),
    RECENT_30D(
        id = "recent_30d",
        titleRes = R.string.smart_playlist_recent_30d_title,
        subtitleRes = R.string.smart_playlist_recent_30d_subtitle,
        title = "Recent (30d)",
        subtitle = "Added or downloaded in the last 30 days",
    ),
    TOP_50(
        id = "top_50",
        titleRes = R.string.smart_playlist_top_50_title,
        subtitleRes = R.string.smart_playlist_top_50_subtitle,
        title = "Top 50",
        subtitle = "Most played by real listening time",
    ),
    FORGOTTEN(
        id = "forgotten",
        titleRes = R.string.smart_playlist_forgotten_title,
        subtitleRes = R.string.smart_playlist_forgotten_subtitle,
        title = "Forgotten",
        subtitle = "Liked or in library with little play time",
    ),
    ;

    companion object {
        fun fromId(id: String?): SmartPlaylistPreset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TOP_50
    }
}

object SmartPlaylistEngine {
    /**
     * [deviceFiles] answers, for a song, whether its download is still on the device and
     * whether that file is FLAC. Pass `null` while the device files are not known yet:
     * then no song is dropped for a missing file.
     */
    fun evaluate(
        preset: SmartPlaylistPreset,
        songs: List<Song>,
        formatsBySongId: Map<String, FormatEntity>,
        now: LocalDateTime = LocalDateTime.now(),
        deviceFiles: DeviceFiles? = null,
    ): List<Song> {
        val cutoff30d = now.minusDays(30)
        // A download whose file was deleted outside the app is not playable offline.
        val present =
            if (deviceFiles == null) {
                songs
            } else {
                songs.filter { s -> s.song.dateDownload == null || s.song.isLocal || deviceFiles.isOnDevice(s) }
            }
        val filtered =
            when (preset) {
                SmartPlaylistPreset.HI_RES -> present
                    .filter { s ->
                        val fmt = formatsBySongId[s.id]
                        val isFlac = fmt.isFlacFormat()
                        val isHiResBits = (fmt?.bitsPerSample ?: 0) >= 24
                        val isHiResRate = (fmt?.sampleRate ?: 0) > 48_000
                        val isHiResBitrate = isFlac && (fmt?.bitrate ?: 0) > 1_200_000
                        isHiResBits || isHiResRate || isHiResBitrate
                    }
                    .sortedWith(
                        compareByDescending<Song> { formatsBySongId[it.id]?.bitsPerSample ?: 0 }
                            .thenByDescending { formatsBySongId[it.id]?.sampleRate ?: 0 }
                            .thenByDescending { formatsBySongId[it.id]?.bitrate ?: 0 },
                    )

                SmartPlaylistPreset.FLAC_OFFLINE -> present
                    .filter { s ->
                        val fmt = formatsBySongId[s.id]
                        val hasLocal = s.song.dateDownload != null || s.song.isLocal
                        // A FLAC downloaded from Qobuz has no FormatEntity until it is played once.
                        val isFlac = fmt.isFlacFormat() || deviceFiles?.isFlacOnDevice(s) == true
                        isFlac && hasLocal
                    }
                    .sortedByDescending {
                        it.song.dateDownload ?: it.song.dateModified ?: it.song.inLibrary ?: LocalDateTime.MIN
                    }

                SmartPlaylistPreset.RECENT_30D -> present
                    .filter { s ->
                        val added = s.song.dateDownload ?: s.song.inLibrary ?: s.song.dateModified
                        added != null && !added.isBefore(cutoff30d)
                    }
                    .sortedByDescending {
                        it.song.dateDownload ?: it.song.inLibrary ?: it.song.dateModified ?: LocalDateTime.MIN
                    }

                SmartPlaylistPreset.TOP_50 -> present
                    .filter { it.song.totalPlayTime > 0L }
                    .sortedByDescending { it.song.totalPlayTime }
                    .take(50)

                SmartPlaylistPreset.FORGOTTEN -> present
                    .filter {
                        it.song.liked ||
                            it.song.inLibrary != null ||
                            it.song.isLocal ||
                            it.song.dateDownload != null
                    }
                    .sortedBy { it.song.totalPlayTime }
                    .take(50)
            }
        return deduplicateByTrackIdentity(filtered)
    }

    interface DeviceFiles {
        fun isOnDevice(song: Song): Boolean

        fun isFlacOnDevice(song: Song): Boolean
    }

    private fun FormatEntity?.isFlacFormat(): Boolean {
        if (this == null) return false
        return mimeType.contains("flac", ignoreCase = true) ||
            codecs.contains("flac", ignoreCase = true)
    }

    /**
     * Evita duplicatas quando a mesma faixa existe no banco tanto como item sincronizado quanto
     * como arquivo local escaneado do MediaStore (mantém o primeiro na ordem de prioridade).
     */
    private fun deduplicateByTrackIdentity(songs: List<Song>): List<Song> {
        if (songs.size <= 1) return songs
        val seen = HashSet<String>(songs.size)
        return songs.filter { s ->
            val title = s.song.title.trim().lowercase()
            val artist = s.artists.firstOrNull()?.name?.trim()?.lowercase().orEmpty()
            if (title.isEmpty()) return@filter true
            seen.add("$title|$artist")
        }
    }
}
