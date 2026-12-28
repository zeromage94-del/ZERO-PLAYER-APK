/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.app.init

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.Buffer
import okio.IOException

/** Capa gravada dentro de um arquivo FLAC/MP3. O Coil a reduz para o tamanho pedido ao decodificar. */
data class EmbeddedCover(val uri: Uri)

internal class EmbeddedCoverKeyer : Keyer<EmbeddedCover> {
    override fun key(data: EmbeddedCover, options: Options): String = "embedded-cover:${data.uri}"
}

internal class EmbeddedCoverFetcher(
    private val context: Context,
    private val cover: EmbeddedCover,
    private val options: Options,
    private val diskCache: DiskCache?,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        // Para uma linha de lista, a miniatura já feita: abrir o arquivo de música e reduzir uma capa de vários MB
        // a cada linha era o que fazia as listas de baixadas aparecerem sem imagem.
        val isSmall = maxOf(options.size.width.pxOrElse { Int.MAX_VALUE }, options.size.height.pxOrElse { Int.MAX_VALUE }) <= THUMBNAIL_PX
        val thumbnails = diskCache?.takeIf { isSmall && options.diskCachePolicy.readEnabled && options.diskCachePolicy.writeEnabled }
        thumbnails?.openSnapshot(thumbnailKey)?.let { return thumbnailResult(thumbnails, it) }

        val bytes = readPermits.withPermit { readCover() } ?: return null
        thumbnails?.let { cache -> saveThumbnail(cache, bytes)?.let { return thumbnailResult(cache, it) } }
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), options.fileSystem),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    private val thumbnailKey get() = "embedded-cover-$THUMBNAIL_PX:${cover.uri}"

    private fun thumbnailResult(
        cache: DiskCache,
        snapshot: DiskCache.Snapshot,
    ) = SourceFetchResult(
        source = ImageSource(file = snapshot.data, fileSystem = cache.fileSystem, diskCacheKey = thumbnailKey, closeable = snapshot),
        mimeType = "image/jpeg",
        dataSource = DataSource.DISK,
    )

    private fun saveThumbnail(
        cache: DiskCache,
        bytes: ByteArray,
    ): DiskCache.Snapshot? {
        val bitmap = decodeThumbnail(bytes) ?: return null
        return try {
            val editor = cache.openEditor(thumbnailKey) ?: return null
            try {
                cache.fileSystem.write(editor.data) { bitmap.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_QUALITY, outputStream()) }
                editor.commitAndOpenSnapshot()
            } catch (_: IOException) {
                editor.abort()
                null
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeThumbnail(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val shortSide = minOf(bounds.outWidth, bounds.outHeight)
        if (shortSide <= 0) return null
        var sample = 1
        while (shortSide / (sample * 2) >= THUMBNAIL_PX) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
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
            EmbeddedCoverFetcher(context, data, options, imageLoader.diskCache)
    }

    private companion object {
        const val THUMBNAIL_PX = 320
        const val THUMBNAIL_QUALITY = 90

        /** Cada leitura põe a capa inteira na memória: no máximo duas ao mesmo tempo. */
        val readPermits = Semaphore(2)
    }
}
