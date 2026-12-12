/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.engine

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import timber.log.Timber

/** Itag dos bytes guardados, gravado no próprio cache: o formato no banco pode ser trocado por outro pedido. */
internal const val CACHED_ITAG_METADATA_KEY = ContentMetadata.KEY_CUSTOM_PREFIX + "itag"

private const val UNKNOWN_ITAG = -1L
private val URL_ITAG = Regex("[?&/]itag[=/](\\d+)")

/**
 * Deixa [key] pronta para receber bytes do formato [itag] e devolve `true` se descartou bytes de outro formato.
 *
 * `stream_v2_YT_MUSIC_<id>` é uma chave só por faixa. Sem esta conferência, um WebM/Opus parcial recebia o
 * resto de um MP4/AAC (ou de outro Opus) e o extrator falhava com "No valid varint length mask found".
 * Bytes sem itag gravado (versões anteriores) só ficam se o tamanho registrado provar que é o mesmo arquivo.
 * Nos downloads, só vale para o que ainda está sendo baixado; um download concluído nunca passa por aqui.
 */
internal fun prepareCachedStreamFormat(
    playerCache: Cache,
    key: String,
    itag: Int,
    contentLength: Long?,
): Boolean =
    runCatching {
        val metadata = playerCache.getContentMetadata(key)
        val cachedItag = metadata.get(CACHED_ITAG_METADATA_KEY, UNKNOWN_ITAG)
        val hasBytes = playerCache.getCachedSpans(key).isNotEmpty()
        val sameFile =
            if (cachedItag != UNKNOWN_ITAG) {
                cachedItag == itag.toLong()
            } else {
                val recordedLength = metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
                recordedLength > 0L && recordedLength == contentLength
            }
        val evict = hasBytes && !sameFile
        if (evict) {
            Timber.tag("PlaybackCache").w("Discarding %s: cached itag=%d, new itag=%d", key, cachedItag, itag)
            playerCache.removeResource(key)
        }
        if (evict || cachedItag != itag.toLong()) {
            val mutations = ContentMetadataMutations().set(CACHED_ITAG_METADATA_KEY, itag.toLong())
            // Com um leitor ainda aberto o cache mantém os metadados: o tamanho antigo cortaria o arquivo novo.
            if (!sameFile) mutations.remove(ContentMetadata.KEY_CONTENT_LENGTH)
            playerCache.applyContentMetadataMutations(key, mutations)
        }
        evict
    }.onFailure {
        Timber.tag("PlaybackCache").w(it, "Could not check the cached format of %s", key)
    }.getOrDefault(false)

/** Itag presente na URL do googlevideo, ou [fallback] quando a URL não informa (ex.: proxy do extrator). */
internal fun itagFromStreamUrl(
    url: String,
    fallback: Int = 0,
): Int = URL_ITAG.find(url)?.groupValues?.get(1)?.toIntOrNull() ?: fallback
