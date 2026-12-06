package moe.rukamori.archivetune.localmedia

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import timber.log.Timber

/**
 * Tags de um áudio aberto de fora do app ("Abrir com" / compartilhar).
 *
 * Antes só o nome do arquivo era usado. Agora título, artista, álbum, duração e capa vêm das
 * tags do próprio arquivo; o que o arquivo não tiver fica vazio (nada é inventado) e o título
 * cai no nome do arquivo, como antes.
 */
data class ExternalAudioTags(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationSec: Int,
    val artworkUri: String?,
) {
    companion object {
        private const val ArtworkDir = "external_audio_artwork"
        private const val MaxArtworkFiles = 40

        /** Lê as tags (chamar fora da thread principal). Nunca lança: falhas viram campos vazios. */
        fun read(context: Context, uri: Uri): ExternalAudioTags {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, uri)
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val artwork = retriever.embeddedPicture?.let { saveArtwork(context, uri, it) }
                ExternalAudioTags(
                    title = clean(title),
                    artist = clean(artist),
                    album = clean(album),
                    durationSec = durationSeconds(durationMs),
                    artworkUri = artwork,
                )
            } catch (error: Throwable) {
                Timber.w(error, "Falha ao ler tags do áudio externo")
                ExternalAudioTags(null, null, null, -1, null)
            } finally {
                runCatching { retriever.release() }
            }
        }

        fun clean(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

        /** Duração em segundos (-1 quando desconhecida, como no resto do app). */
        fun durationSeconds(durationMs: String?): Int {
            val ms = durationMs?.trim()?.toLongOrNull() ?: return -1
            return if (ms > 0) ((ms + 500) / 1000).toInt() else -1
        }

        /** Vários artistas numa tag ("A; B"; barra não separa: "AC/DC") viram uma lista; o texto de cada um é mantido. */
        fun splitArtists(artist: String?): List<String> =
            clean(artist)
                ?.split(';', '\u0000')
                ?.mapNotNull { clean(it) }
                ?.distinct()
                .orEmpty()

        private fun saveArtwork(context: Context, uri: Uri, bytes: ByteArray): String? {
            val ext = imageExtension(bytes) ?: return null
            val dir = File(context.cacheDir, ArtworkDir).apply { mkdirs() }
            val file = File(dir, "${sha1(uri.toString() + ":" + bytes.size)}.$ext")
            if (!file.exists() || file.length() != bytes.size.toLong()) {
                file.writeBytes(bytes)
            }
            prune(dir, keep = file)
            return FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file).toString()
        }

        /** Mantém o cache de capas pequeno: só as mais recentes ficam. */
        private fun prune(dir: File, keep: File) {
            val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            files.drop(MaxArtworkFiles).filter { it != keep }.forEach { it.delete() }
        }

        fun imageExtension(bytes: ByteArray): String? = when {
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "jpg"
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "png"
            bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() -> "webp"
            else -> null
        }

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
