package moe.rukamori.archivetune.library

import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.Song
import java.time.LocalDateTime

enum class SmartPlaylistPreset(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    HI_RES(
        id = "hires",
        title = "Hi-Res Lossless",
        subtitle = "FLAC 24-bit ou >48 kHz reais",
    ),
    FLAC_OFFLINE(
        id = "flac_offline",
        title = "FLAC Offline",
        subtitle = "Faixas lossless disponíveis no aparelho",
    ),
    RECENT_30D(
        id = "recent_30d",
        title = "Recentes (30d)",
        subtitle = "Adicionadas ou baixadas nos últimos 30 dias",
    ),
    TOP_50(
        id = "top_50",
        title = "Top 50",
        subtitle = "Mais ouvidas por tempo real de reprodução",
    ),
    FORGOTTEN(
        id = "forgotten",
        title = "Esquecidas",
        subtitle = "Curtidas ou na biblioteca com pouco tempo ouvido",
    ),
    ;

    companion object {
        fun fromId(id: String?): SmartPlaylistPreset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TOP_50
    }
}

object SmartPlaylistEngine {
    fun evaluate(
        preset: SmartPlaylistPreset,
        songs: List<Song>,
        formatsBySongId: Map<String, FormatEntity>,
        now: LocalDateTime = LocalDateTime.now(),
    ): List<Song> {
        val cutoff30d = now.minusDays(30)
        return when (preset) {
            SmartPlaylistPreset.HI_RES -> songs
                .filter { s ->
                    val fmt = formatsBySongId[s.id]
                    val isFlac = fmt?.mimeType?.contains("flac", ignoreCase = true) == true
                    val isHiResBits = (fmt?.bitsPerSample ?: 0) >= 24
                    val isHiResRate = (fmt?.sampleRate ?: 0) > 48_000
                    val isHiResBitrate = isFlac && (fmt?.bitrate ?: 0) > 1_200_000
                    isHiResBits || isHiResRate || isHiResBitrate
                }
                .sortedByDescending { formatsBySongId[it.id]?.sampleRate ?: 0 }

            SmartPlaylistPreset.FLAC_OFFLINE -> songs
                .filter { s ->
                    val fmt = formatsBySongId[s.id]
                    val isFlac = fmt?.mimeType?.contains("flac", ignoreCase = true) == true
                    val hasLocal = s.song.dateDownload != null || s.song.isLocal
                    isFlac && hasLocal
                }
                .sortedByDescending { it.song.dateDownload ?: it.song.inLibrary ?: LocalDateTime.MIN }

            SmartPlaylistPreset.RECENT_30D -> songs
                .filter { s ->
                    val added = s.song.dateDownload ?: s.song.inLibrary
                    added != null && !added.isBefore(cutoff30d)
                }
                .sortedByDescending { it.song.dateDownload ?: it.song.inLibrary ?: LocalDateTime.MIN }

            SmartPlaylistPreset.TOP_50 -> songs
                .filter { it.song.totalPlayTime > 0L }
                .sortedByDescending { it.song.totalPlayTime }
                .take(50)

            SmartPlaylistPreset.FORGOTTEN -> songs
                .filter { it.song.liked || it.song.inLibrary != null }
                .sortedBy { it.song.totalPlayTime }
                .take(50)
        }
    }
}
