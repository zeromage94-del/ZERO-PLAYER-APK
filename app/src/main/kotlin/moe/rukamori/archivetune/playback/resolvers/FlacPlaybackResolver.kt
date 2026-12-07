/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.resolvers

import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.FlacQuality
import moe.rukamori.archivetune.constants.FlacStreamingQualityKey
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.extensions.findNextMediaItemById
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import timber.log.Timber

internal fun MusicService.resolveFlacPlaybackDataSpec(
    dataSpec: DataSpec,
    mediaId: String,
    shouldBypassFlac: Boolean,
    currentSource: PlaybackSource,
    lowDataEnabled: Boolean,
    isMeteredConnection: Boolean,
): DataSpec? {
    // Local-First: se o arquivo FLAC ou MP3 já existe íntegro no disco, toca direto (0 ms de rede, funciona offline).
    val localDataSpec = runCatching {
        runBlocking(Dispatchers.IO) {
            var song = database.song(mediaId).firstOrNull()
            if (song == null) {
                val metadata = (dataSpec.customData as? MediaMetadata)
                    ?: withContext(Dispatchers.Main) {
                        player.currentMediaItem?.takeIf { it.mediaId == mediaId }?.metadata
                            ?: player.findNextMediaItemById(mediaId)?.metadata
                    }
                if (metadata != null) song = createTransientSongFromMedia(metadata)
            }
            val s = song ?: return@runBlocking null
            val artistStr = s.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
            val albumStr = s.song.albumName.orEmpty()
            val local = moe.rukamori.archivetune.download.FlacDownloader.findHealthyLocalAudio(
                context = this@resolveFlacPlaybackDataSpec,
                title = s.song.title,
                artist = artistStr,
                album = albumStr,
            ) ?: return@runBlocking null
            Timber.tag("FLAC_PLAYBACK").i(
                "Local-First hit: '%s' -> %s (%s-bit/%s Hz)",
                s.song.title, local.codec, local.bitsPerSample ?: "-", local.sampleRateHz ?: "-",
            )
            // Registra o formato real lido do arquivo local para o selo "FLAC Offline / MP3 320 Offline" no Tocando Agora.
            val formatKey = formatIdForSource(mediaId, PlaybackSource.FLAC)
            database.transaction {
                upsert(
                    moe.rukamori.archivetune.db.entities.FormatEntity(
                        id = formatKey,
                        itag = 0,
                        mimeType = if (local.codec == "flac") "audio/flac" else "audio/mpeg",
                        codecs = local.codec,
                        bitrate = if (local.codec == "mp3") 320_000 else 0,
                        sampleRate = local.sampleRateHz,
                        contentLength = local.sizeBytes,
                        loudnessDb = null,
                        playbackUrl = "local_offline",
                        bitsPerSample = local.bitsPerSample,
                    ),
                )
            }
            dataSpec.buildUpon().setUri(local.uri).build()
        }
    }.getOrNull()
    if (localDataSpec != null) return localDataSpec

    val losslessResult = if (!shouldBypassFlac && currentSource == PlaybackSource.FLAC) {
        val isOffline = connectivityManager.activeNetwork == null

        if (isOffline) {
            Timber.tag("FLAC_PLAYBACK").d("Bypassed FLAC due to offline")
            null
        } else {
            try {
                runBlocking(Dispatchers.IO) {
                    val quality = dataStore.get(FlacStreamingQualityKey, FlacQuality.CD.name).toEnum(FlacQuality.CD)
                    var song = database.song(mediaId).firstOrNull()

                    if (song == null) {
                        Timber.tag("FLAC_PLAYBACK").w("Song $mediaId not found in DB for FLAC resolving, attempting to create transient song")
                        val metadata = (dataSpec.customData as? MediaMetadata)
                            ?: withContext(Dispatchers.Main) {
                                player.currentMediaItem?.takeIf { it.mediaId == mediaId }?.metadata
                                    ?: player.findNextMediaItemById(mediaId)?.metadata
                            }

                        if (metadata != null) {
                            song = createTransientSongFromMedia(metadata)
                        }
                    }

                    val result = song?.let {
                        Timber.tag("FLAC_PLAYBACK").d("Resolving FLAC for: ${it.song.title} (ISRC: ${it.song.isrc ?: "none"}, mediaId: $mediaId)")
                        losslessStreamResolver.resolve(it, quality)
                    }

                    val formatKey = formatIdForSource(mediaId, PlaybackSource.FLAC)

                    if (result != null) {
                        Timber.tag("FLAC_PLAYBACK").i("FLAC resolved successfully: origin=${result.origin}, ${result.bitsPerSample ?: "?"}-bit/${result.sampleRateHz ?: "?"} Hz")
                        if (enableMemoryCache) {
                            losslessUrlCache.put(formatKey, result)
                        }
                    } else {
                        Timber.tag("FLAC_PLAYBACK").w("FLAC resolver returned NULL for $mediaId")
                        losslessUrlCache.remove(formatKey)
                    }
                    result
                }
            } catch (e: InterruptedException) {
                Timber.tag("FLAC_PLAYBACK").d("FLAC resolving interrupted by player skip")
                losslessUrlCache.remove(formatIdForSource(mediaId, PlaybackSource.FLAC))
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Timber.tag("FLAC_PLAYBACK").e(e, "FLAC resolve failed")
                losslessUrlCache.remove(formatIdForSource(mediaId, PlaybackSource.FLAC))
                null
            }
        }
    } else {
        Timber.tag("FLAC_PLAYBACK").d("Bypassed FLAC due to shouldBypassFlac=$shouldBypassFlac (lowDataEnabled=$lowDataEnabled, isMetered=$isMeteredConnection)")
        null
    }

    if (losslessResult != null && losslessResult.url.isNotBlank()) {
        return buildResolvedFlacDataSpec(
            dataSpec = dataSpec,
            mediaId = mediaId,
            streamUrl = losslessResult,
        )
    }

    return null
}
