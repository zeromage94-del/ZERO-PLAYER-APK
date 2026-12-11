package moe.rukamori.archivetune.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import java.io.File
import java.io.IOException

data class M3uEntry(
    val title: String,
    val artist: String,
    val durationSec: Int,
    val relativePath: String,
)

/** Faixa de qualquer origem (Spotify, YouTube Music, biblioteca local) para exportar em `.m3u8`. */
data class M3uTrack(
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
)

data class M3uExportResult(
    val fileName: String,
    val displayPath: String,
    val exportedCount: Int,
    val totalTracks: Int,
)

/**
 * Exporta playlists para formato padrão `.m3u8` com caminhos relativos (`../Artista/Álbum/Faixa.flac`),
 * compatível com o Zero Music (Windows) e players de áudio em geral. Procura os arquivos na pasta SAF
 * escolhida ou em `Music/ZeroPlayer` (e na pasta legada `Music/YumaPlayer`). O `.m3u8` fica em
 * `<raiz>/Playlists/`.
 */
object PlaylistM3uExporter {
    private const val PLAYLISTS_DIR = "Playlists"
    private const val M3U_MIME = "audio/x-mpegurl"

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

    fun SpotifyTrack.toM3uTrack(): M3uTrack =
        M3uTrack(
            title = name,
            artist = artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", "),
            album = album?.name.orEmpty(),
            durationSec = if (durationMs > 0) durationMs / 1000 else -1,
        )

    suspend fun exportSpotifyPlaylist(
        context: Context,
        playlistName: String,
        tracks: List<SpotifyTrack>,
    ): M3uExportResult = exportPlaylist(context, playlistName, tracks.distinctBy { it.id }.map { it.toM3uTrack() })

    suspend fun exportPlaylist(
        context: Context,
        playlistName: String,
        tracks: List<M3uTrack>,
    ): M3uExportResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val saf = FlacDownloader.safManager(app)
        val entries = ArrayList<M3uEntry>()
        for (track in tracks) {
            val albumName = FlacDownloader.folderAlbumName(track.album, null)
            val artistDir = sanitizeFileName(track.artist)
            val albumDir = sanitizeFileName(albumName)
            for (folder in DownloadStorage.readFolders(app, saf, track.artist, albumName)) {
                val names = folder.entries().map { it.name }
                val matched =
                    LibraryCheck.findExisting(track.title, names)
                        ?: names.firstOrNull { LibraryCheck.isMp3Of(track.title, it) }
                        ?: continue
                val prefix = if (folder.isLegacyRoot()) "../../${DownloadStorage.LEGACY_ROOT_DIR}" else ".."
                entries.add(
                    M3uEntry(
                        title = track.title,
                        artist = track.artist,
                        durationSec = track.durationSec,
                        relativePath = "$prefix/$artistDir/$albumDir/$matched",
                    ),
                )
                break
            }
        }
        val fileName = "${sanitizeFileName(playlistName)}.m3u8"
        val displayPath = write(app, fileName, buildM3u8(playlistName, entries))
        M3uExportResult(fileName = fileName, displayPath = displayPath, exportedCount = entries.size, totalTracks = tracks.size)
    }

    private fun AlbumFolder.isLegacyRoot(): Boolean = when (this) {
        is AlbumFolder.MediaStoreFolder -> relativePath.contains("/${DownloadStorage.LEGACY_ROOT_DIR}/")
        is AlbumFolder.FileFolder -> dir.absolutePath.contains("${File.separator}${DownloadStorage.LEGACY_ROOT_DIR}${File.separator}")
        is AlbumFolder.Saf -> false
    }

    private suspend fun write(context: Context, fileName: String, content: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val tree = context.dataStore.getAsync(DownloadLocationUriKey, "").takeIf { it.isNotEmpty() }?.let(Uri::parse)
        if (tree != null) {
            val root = DocumentFile.fromTreeUri(context, tree)?.takeIf { it.canWrite() }
                ?: throw IOException("Pasta SAF sem escrita")
            val dir = root.findFile(PLAYLISTS_DIR)?.takeIf { it.isDirectory } ?: root.createDirectory(PLAYLISTS_DIR)
                ?: throw IOException("Não deu para criar $PLAYLISTS_DIR")
            dir.findFile(fileName)?.delete()
            val file = dir.createFile(M3U_MIME, fileName) ?: throw IOException("createFile devolveu null")
            context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(bytes) }
                ?: throw IOException("Sem acesso ao arquivo")
            return "${root.name.orEmpty()}/$PLAYLISTS_DIR/${file.name ?: fileName}"
        }
        val relative = "${Environment.DIRECTORY_MUSIC}/${DownloadStorage.ROOT_DIR}/$PLAYLISTS_DIR/"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            // Substitui a exportação anterior com o mesmo nome (do próprio app).
            runCatching {
                resolver.delete(
                    collection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                    arrayOf(relative, fileName),
                )
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, M3U_MIME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert devolveu null")
            try {
                resolver.openOutputStream(uri, "w")?.use { it.write(bytes) } ?: throw IOException("Sem stream de escrita")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return "$relative$fileName"
        }
        val dir = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), DownloadStorage.ROOT_DIR), PLAYLISTS_DIR)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("mkdirs falhou: ${dir.absolutePath}")
        val out = File(dir, fileName)
        out.writeBytes(bytes)
        return out.absolutePath
    }
}
