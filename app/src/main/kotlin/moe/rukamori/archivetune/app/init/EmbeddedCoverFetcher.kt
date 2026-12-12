/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.app.init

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
