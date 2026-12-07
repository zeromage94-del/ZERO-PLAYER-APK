package moe.rukamori.archivetune.download

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import java.io.File

data class M3uEntry(
    val title: String,
    val artist: String,
    val durationSec: Int,
    val relativePath: String,
)

data class M3uExportResult(
    val file: File,
    val exportedCount: Int,
    val totalTracks: Int,
)

/**
 * Exporta playlists para formato padrão `.m3u8` com caminhos relativos (`../Artista/Álbum/Faixa.flac`),
 * compatível com o Zero Music (Windows) e players de áudio em geral.
 */
object PlaylistM3uExporter {
    fun buildM3u8(playlistName: String, entries: List<M3uEntry>): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:$playlistName")
        for (entry in entries) {
            val dur = entry.durationSec.coerceAtLeast(-1)
            val label = if (entry.artist.isNotBlank()) "${entry.artist} - ${entry.title}" else entry.title
            appendLine("#EXTINF:$dur,$label")
            appendLine(entry.relativePath.replace('\\', '/'))
        }
    }

    suspend fun exportSpotifyPlaylist(
        context: Context,
        playlistName: String,
        tracks: List<SpotifyTrack>,
    ): M3uExportResult = withContext(Dispatchers.IO) {
        val yumaDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "YumaPlayer")
        val playlistsDir = File(yumaDir, "Playlists").apply { mkdirs() }
        val entries = ArrayList<M3uEntry>()
        for (track in tracks.distinctBy { it.id }) {
            val artist = track.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
            val album = FlacDownloader.folderAlbumName(track.album?.name.orEmpty(), null)
            val artistDir = sanitizeFileName(artist)
            val albumDir = sanitizeFileName(album)
            val dir = File(File(yumaDir, artistDir), albumDir)
            if (!dir.isDirectory) continue
            val names = dir.list()?.toList().orEmpty()
            val matchedName =
                LibraryCheck.findExisting(track.name, names)
                    ?: names.firstOrNull { LibraryCheck.isMp3Of(track.name, it) }
                    ?: continue
            entries.add(
                M3uEntry(
                    title = track.name,
                    artist = artist,
                    durationSec = if (track.durationMs > 0) track.durationMs / 1000 else -1,
                    relativePath = "../$artistDir/$albumDir/$matchedName",
                ),
            )
        }
        val outFile = File(playlistsDir, "${sanitizeFileName(playlistName)}.m3u8")
        outFile.writeText(buildM3u8(playlistName, entries), Charsets.UTF_8)
        M3uExportResult(file = outFile, exportedCount = entries.size, totalTracks = tracks.distinctBy { it.id }.size)
    }
}
