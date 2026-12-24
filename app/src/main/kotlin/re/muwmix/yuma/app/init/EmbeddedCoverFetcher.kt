/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.app.init

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import okio.Buffer

/** Capa gravada dentro de um arquivo FLAC/MP3. O Coil a reduz para o tamanho pedido ao decodificar. */
data class EmbeddedCover(val uri: Uri)

internal class EmbeddedCoverKeyer : Keyer<EmbeddedCover> {
    override fun key(data: EmbeddedCover, options: Options): String = "embedded-cover:${data.uri}"
}

internal class EmbeddedCoverFetcher(
    private val context: Context,
    private val cover: EmbeddedCover,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val bytes = readCover() ?: return null
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), options.fileSystem),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    private fun readCover(): ByteArray? {
        // Caminho rápido para FLAC: lê apenas o bloco PICTURE no cabeçalho em Kotlin puro (< 1 ms),
        // evitando instanciar MediaMetadataRetriever / Stagefright nativo e picos de NativeAlloc GC.
        val flacCover =
            runCatching {
                context.contentResolver.openInputStream(cover.uri)?.use { stream ->
                    re.muwmix.yuma.download.FlacMetadataWriter.readPictureBytes(stream)
                }
            }.getOrNull()
        if (flacCover != null && flacCover.isNotEmpty()) return flacCover

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, cover.uri)
            retriever.embeddedPicture
        } catch (_: RuntimeException) {
            // Arquivo apagado ou ilegível: a tela mostra o ícone.
            null
        } finally {
            retriever.release()
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<EmbeddedCover> {
        override fun create(data: EmbeddedCover, options: Options, imageLoader: ImageLoader): Fetcher =
            EmbeddedCoverFetcher(context, data, options)
    }
}
