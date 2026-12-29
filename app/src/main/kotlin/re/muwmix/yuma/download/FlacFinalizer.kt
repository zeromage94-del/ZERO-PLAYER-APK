/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.exoplayer.offline.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.RemoveYoutubeCopyAfterFlacUpgradeKey
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.flaccore.streaming.FlacTrackInfo
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.PreferenceStore
import timber.log.Timber
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal data class FlacFinalizeRequest(
    val workId: UUID,
    val song: Song,
    val title: String,
    val artist: String,
    val album: String,
    val baseName: String,
    val tmp: File,
    val target: AlbumFolder,
    val prefetchedCover: ByteArray?,
    val prefetchedLyrics: String?,
    val trackInfo: FlacTrackInfo?,
    val entryPoint: FlacDownloaderEntryPoint,
    val supersededFlacUri: Uri?,
    val requestedQuality: FlacQuality,
    val trackNumber: Int?,
    val discNumber: Int?,
    val cdQualityFallback: Boolean,
    val startedAtMs: Long,
    val queuedOthers: Int,
    val allowFallback: Boolean,
    val markLosslessUnavailableOnSave: Boolean = false,
)

internal sealed interface FlacFinalizeOutcome {
    data class Saved(
        val bytes: Long,
        val ext: String,
        val bitsPerSample: Int,
    ) : FlacFinalizeOutcome

    data class FallbackToYouTube(
        val reason: FlacDownloader.FlacFailureReason,
        val detail: String?,
    ) : FlacFinalizeOutcome

    data class Failed(
        val reason: FlacDownloader.FlacFailureReason,
        val detail: String?,
    ) : FlacFinalizeOutcome

    data object Retry : FlacFinalizeOutcome
}

/**
 * Executa a fase de disco (dentro de `diskWriteSemaphore`):
 * - Valida o contêiner e integridade do arquivo baixado (FLAC STREAMINFO / tamanho mínimo MP3);
 * - Grava tags Vorbis/FLAC + capa embutida com troca atômica set-aside;
 * - Isola falhas secundárias pós-salvamento (DB, catálogo, limpeza de cópias antigas, `.lrc`)
 *   para nunca classificar um FLAC já salvo como corrompido nem disparar fallback ao YouTube;
 * - Preserva `.part` em interrupções por restrição/pausa do WorkManager.
 */
internal class FlacFinalizer(
    private val context: Context,
    private val canRetryWrite: () -> Boolean,
    private val isStopped: () -> Boolean,
    private val wasCancelledByUser: suspend () -> Boolean,
) {
    suspend fun finalize(req: FlacFinalizeRequest): FlacFinalizeOutcome {
        val song = req.song
        val title = req.title
        val artist = req.artist
        val album = req.album
        val baseName = req.baseName
        val tmp = req.tmp
        val target = req.target
        val entryPoint = req.entryPoint

        var fileSaved = false
        var preservePart = false
        var savedBytes = 0L
        var savedExt = "flac"
        var actualBitsPerSample = 16

        return try {
            val header = readHeader { tmp.inputStream() }
            val container = FlacMetadataWriter.sniffContainer(header)
            if (container == "flac" && !LibraryCheck.isHealthy(tmp.length(), header)) {
                return failOrFallback(FlacDownloader.FlacFailureReason.CORRUPT_FILE, "flac header/size invalid", req.allowFallback)
            }
            if (container == "ogg") {
                return failOrFallback(
                    FlacDownloader.FlacFailureReason.INVALID_FORMAT,
                    "ogg/opus rejected (reserved for YouTube fallback)",
                    req.allowFallback,
                )
            }
            if ((container == "mp3" || container == "m4a") && tmp.length() < LibraryCheck.MIN_AUDIO_BYTES) {
                return failOrFallback(FlacDownloader.FlacFailureReason.CORRUPT_FILE, "$container truncated", req.allowFallback)
            }
            if (container == "desconhecido") {
                return failOrFallback(FlacDownloader.FlacFailureReason.INVALID_FORMAT, "non-audio container", req.allowFallback)
            }
            val measuredLossyDurationSec =
                if (container == "mp3" || container == "m4a") {
                    ExistingDownloadLookup.measuredDurationSec(context, Uri.fromFile(tmp))
                        ?: song.song.duration.takeIf { it > 0 }
                } else {
                    null
                }
            if ((container == "mp3" || container == "m4a") &&
                !LibraryCheck.isHighQualityLossyBitrate(tmp.length(), measuredLossyDurationSec)
            ) {
                val avgKbps = measuredLossyDurationSec?.takeIf { it > 0 }?.let { ((tmp.length() * 8L) / (it * 1000L)).toInt() }
                return failOrFallback(
                    FlacDownloader.FlacFailureReason.INVALID_FORMAT,
                    "$container bitrate too low (${avgKbps ?: "?"} kbps < ${LibraryCheck.MIN_HIGH_QUALITY_LOSSY_KBPS} kbps)",
                    req.allowFallback,
                )
            }

            val ext = if (container == "flac") "flac" else container
            savedExt = ext
            actualBitsPerSample =
                if (container == "flac") {
                    LibraryCheck.parseStreamInfo(header)?.bitsPerSample ?: 16
                } else {
                    16
                }
            val mime =
                when (ext) {
                    "flac" -> "audio/flac"
                    "m4a" -> "audio/mp4"
                    else -> "audio/mpeg"
                }
            val taggable = container == "flac"
            val cover = if (taggable) req.prefetchedCover else null
            val artists = song.artists.map { it.name }.filter { it.isNotBlank() }.ifEmpty { listOf(artist) }
            val embeddedLyrics = if (container == "flac") req.prefetchedLyrics else null
            val tags =
                FlacMetadataWriter.Tags(
                    title = song.song.title.ifBlank { title },
                    artists = artists,
                    album = song.song.albumName ?: album.takeIf { it.isNotBlank() },
                    date = song.song.year?.toString(),
                    isrc = song.song.isrc,
                    albumArtist = artist.takeIf { it.isNotBlank() } ?: artists.firstOrNull(),
                    trackNumber = req.trackNumber?.takeIf { it > 0 }?.toString(),
                    discNumber = req.discNumber?.takeIf { it > 0 }?.toString(),
                    lyrics = embeddedLyrics,
                ).completedWith(req.trackInfo)

            val existing = if (container == "flac" || container == "mp3" || container == "m4a") target.entries() else emptyList()
            val sameTitle =
                existing.filter {
                    if (container == "flac") LibraryCheck.isFlacOf(title, it.name) else LibraryCheck.isLossyAudioOf(title, it.name)
                }
            val newDurationSec =
                when {
                    sameTitle.isEmpty() -> null
                    container == "flac" -> SupersededCopyRules.durationSec(LibraryCheck.parseStreamInfo(header))
                    else -> measuredLossyDurationSec
                }
            val replaced = sameTitle.firstOrNull { SupersededCopyRules.canReplace(it, title, artist, newDurationSec, ::durationOf) }
            // Outra gravação com o mesmo título fica intacta, e o arquivo novo recebe um nome livre.
            val savedBaseName =
                SupersededCopyRules.freeBaseName(baseName, ext, existing.filter { it !== replaced }.map { it.name })
            val setAside = replaced?.let { target.rename(it, FlacReplacement.setAsideName(it.name)) }
            if (replaced != null && setAside == null) {
                Timber.tag(LOG_TAG).w("Não deu para renomear '%s'; apagando antes de gravar o novo", replaced.name)
                target.delete(replaced)
            }
            val saved =
                try {
                    (target as? AlbumFolder.FileFolder)
                        ?.takeIf { !taggable }
                        ?.moveInto(tmp, savedBaseName, ext, mime)
                        ?: DownloadStorage.writeWithFallback(
                            context = context,
                            target = target,
                            artist = artist,
                            album = FlacDownloader.folderAlbumName(album, song.song.albumName),
                            baseName = savedBaseName,
                            ext = ext,
                            mime = mime,
                        ) { o -> writeFinal(tmp, o, container, tags, cover) }
                } catch (e: Exception) {
                    if (replaced != null && setAside != null && target.rename(setAside, replaced.name) == null) {
                        Timber.tag(LOG_TAG).w("Não deu para restaurar '%s' (ficou como '%s')", replaced.name, setAside.name)
                    }
                    throw e
                }

            // Ponto de não-retorno: arquivo íntegro já gravado no destino.
            fileSaved = true
            savedBytes = saved.bytes.takeIf { it > 0L } ?: tmp.takeIf { it.exists() }?.length() ?: 0L
            runCatching { setAside?.let { target.delete(it) } }
            ParallelRangeState.deleteTempAndMeta(tmp)

            runCatching {
                FlacDownloader.markDownloaded(entryPoint.database(), song.song, tags)
                val folderAlbum = FlacDownloader.folderAlbumName(album, song.song.albumName)
                if (sameTitle.all { it === replaced }) {
                    LocalAudioIndex.remember(
                        context = context,
                        mediaId = song.song.id,
                        title = title,
                        artist = artist,
                        album = folderAlbum,
                    )
                } else {
                    // A busca por título poderia achar a outra gravação que ficou na pasta: registra o arquivo exato.
                    LocalAudioIndex.adopt(
                        context = context,
                        mediaId = song.song.id,
                        track =
                            DownloadedTrack(
                                title = title,
                                artist = artist,
                                durationSec = null,
                                album = folderAlbum,
                                sizeBytes = savedBytes,
                                uri = saved.uri,
                                codec = ext,
                            ),
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Timber.tag(LOG_TAG).w(err, "Falha pós-salvamento ao registrar '%s' no banco", title)
            }

            if (ext == "flac") {
                runCatching {
                    cleanupSupersededAndRememberQuality(req, header, tags, saved.uri)
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    Timber.tag(LOG_TAG).w(err, "Falha pós-salvamento ao limpar cópias antigas de '%s'", title)
                }
                runCatching {
                    FlacLyricsSidecar.saveResolvedSidecar(
                        target = target,
                        baseName = savedBaseName,
                        resolvedLyrics = embeddedLyrics,
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    Timber.tag(LOG_TAG).w(err, "Falha pós-salvamento ao gravar .lrc de '%s'", title)
                }
            } else if (req.markLosslessUnavailableOnSave) {
                runCatching {
                    DownloadFallbackGuard.markLosslessUnavailable(song.song.id, title, artist, context)
                }
            }

            val elapsedMs = SystemClock.elapsedRealtime() - req.startedAtMs
            Timber.tag("DownloadBench").i(
                "saved '%s' %s %d bytes in %d ms (%.2f MB/s)",
                title,
                ext,
                savedBytes,
                elapsedMs,
                savedBytes / 1_048_576.0 / (elapsedMs.coerceAtLeast(1) / 1000.0),
            )
            if (req.queuedOthers == 0) {
                runCatching {
                    withContext(Dispatchers.Main) {
                        val msg = context.getString(R.string.flac_download_saved, saved.displayPath) +
                            if (container != "flac") " (${ext.uppercase()})" else ""
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            if (ext == "flac") {
                FlacBatchSummaryTracker.recordFlac(savedBytes)
            } else {
                FlacBatchSummaryTracker.recordMp3(savedBytes)
            }
            runCatching { FlacNotificationPresenter.maybeShowBatchSummary(context, req.workId) }
            FlacFinalizeOutcome.Saved(savedBytes, ext, actualBitsPerSample)
        } catch (e: IOException) {
            if (fileSaved) {
                Timber.tag(LOG_TAG).w(e, "Erro de I/O pós-salvamento para '%s' (arquivo já salvo)", title)
                return FlacFinalizeOutcome.Saved(savedBytes, savedExt, actualBitsPerSample)
            }
            when {
                e.isStorageFull() -> FlacFinalizeOutcome.Failed(FlacDownloader.FlacFailureReason.STORAGE_FULL, e.message)
                canRetryWrite() -> {
                    preservePart = true
                    FlacFinalizeOutcome.Retry
                }
                else -> FlacFinalizeOutcome.Failed(FlacDownloader.FlacFailureReason.WRITE_ERROR, e.message ?: e.javaClass.simpleName)
            }
        } catch (e: CancellationException) {
            if (!fileSaved && isStopped() && !wasCancelledByUser()) {
                preservePart = true
            }
            throw e
        } catch (e: FlacMetadataWriter.InvalidFlacException) {
            failOrFallback(FlacDownloader.FlacFailureReason.CORRUPT_FILE, e.message ?: "InvalidFlacException", req.allowFallback)
        } catch (e: SecurityException) {
            if (fileSaved) {
                Timber.tag(LOG_TAG).w(e, "SecurityException pós-salvamento para '%s' (arquivo já salvo)", title)
                return FlacFinalizeOutcome.Saved(savedBytes, savedExt, actualBitsPerSample)
            }
            FlacFinalizeOutcome.Failed(FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE, e.message ?: "SecurityException")
        } catch (e: Exception) {
            if (fileSaved) {
                Timber.tag(LOG_TAG).w(e, "Erro pós-salvamento para '%s' (arquivo FLAC já salvo)", title)
                return FlacFinalizeOutcome.Saved(savedBytes, savedExt, actualBitsPerSample)
            }
            val detail = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(FlacDownloader.FlacFailureReason.CORRUPT_FILE, req.allowFallback)) {
                FlacFinalizeOutcome.FallbackToYouTube(FlacDownloader.FlacFailureReason.CORRUPT_FILE, detail)
            } else {
                FlacFinalizeOutcome.Failed(FlacDownloader.FlacFailureReason.UNKNOWN, detail)
            }
        } finally {
            if (!preservePart) {
                ParallelRangeState.deleteTempAndMeta(tmp)
            }
        }
    }

    private fun failOrFallback(
        reason: FlacDownloader.FlacFailureReason,
        detail: String?,
        allowFallback: Boolean,
    ): FlacFinalizeOutcome =
        if (DownloadFallbackPolicy.shouldFallbackQobuzToYouTube(reason, allowFallback)) {
            FlacFinalizeOutcome.FallbackToYouTube(reason, detail)
        } else {
            FlacFinalizeOutcome.Failed(reason, detail)
        }

    private suspend fun cleanupSupersededAndRememberQuality(
        req: FlacFinalizeRequest,
        header: ByteArray,
        tags: FlacMetadataWriter.Tags,
        savedUri: Uri,
    ) {
        val song = req.song
        val title = req.title
        val artist = req.artist
        val album = req.album
        val entryPoint = req.entryPoint
        val target = req.target
        val newFlacInfo = LibraryCheck.parseStreamInfo(header)
        if (newFlacInfo != null && !req.cdQualityFallback && req.requestedQuality != FlacQuality.CD) {
            ExistingDownloadLookup.rememberSourceQuality(
                context = context,
                songId = song.song.id,
                bits = newFlacInfo.bitsPerSample,
                rate = newFlacInfo.sampleRate,
                title = title,
                artist = artist,
            )
            if (!tags.title.isNullOrBlank() && tags.title != title) {
                ExistingDownloadLookup.rememberSourceQuality(
                    context = context,
                    songId = song.song.id,
                    bits = newFlacInfo.bitsPerSample,
                    rate = newFlacInfo.sampleRate,
                    title = tags.title,
                    artist = tags.artists.joinToString(", ").ifBlank { artist },
                )
            }
        }
        DownloadFallbackGuard.clearLosslessUnavailable(song.song.id, title, artist, context)
        val savedCanonical = LibraryCheck.canonicalMediaKey(savedUri.toString())
        val folderAlbum = FlacDownloader.folderAlbumName(album, song.song.albumName)
        val newDurationSec = SupersededCopyRules.durationSec(newFlacInfo)
        val supersededKey =
            req.supersededFlacUri
                ?.let { LibraryCheck.canonicalMediaKey(it.toString()) }
                ?.takeIf { it != savedCanonical }
        var removedAnySuperseded = false

        val readFolders =
            (listOf(target) + DownloadStorage.readFolders(context, entryPoint.safDirectoryManager(), artist, folderAlbum))
                .distinctBy { it.folderKey() }
        for (folder in readFolders) {
            val candidates =
                folder.entries().filter { entry ->
                    LibraryCheck.isLossyAudioOf(title, entry.name) ||
                        (entry.name.endsWith(".ogg", ignoreCase = true) && LibraryCheck.sameTrack(title, entry.name.substringBeforeLast('.'))) ||
                        (supersededKey != null && LibraryCheck.canonicalMediaKey(entry.uri.toString()) == supersededKey)
                }
            for (old in candidates) {
                val names = listOf(old.name.substringBeforeLast('.'))
                if (!SupersededCopyRules.isSameRecording(title, artist, newDurationSec, names, artist, durationOf(old))) {
                    Timber.tag(LOG_TAG).i("Cópia mantida, pode ser outra gravação: '%s'", old.name)
                    continue
                }
                if (folder.delete(old)) {
                    removedAnySuperseded = true
                    Timber.tag(LOG_TAG).i("Cópia antiga removida após upgrade para FLAC: '%s'", old.name)
                }
            }
        }

        val superseded =
            ExistingDownloadLookup.findSupersededCopies(
                context = context,
                title = title,
                artist = artist,
                durationSec = song.song.duration.takeIf { it > 0 },
                album = folderAlbum,
                newFlacInfo = newFlacInfo,
                savedUri = savedUri,
            )
        for (oldUri in superseded.lowerFlacUris + superseded.mp3Uris) {
            if (FlacDownloader.deleteUriDirectly(context, oldUri)) {
                removedAnySuperseded = true
                Timber.tag(LOG_TAG).i("Cópia inferior (16-bit/MP3) removida após upgrade para FLAC: %s", oldUri)
            }
        }

        val candidateYtIds =
            LinkedHashSet<String>().apply {
                if (DownloadFallbackPolicy.isDirectYouTubeId(song.song.id)) add(song.song.id)
                if (SpotifyPlaceholders.isPlaceholder(song.song.id)) {
                    val cleanSpId = LikeSourceResolver.extractCleanSpotifyId(song.song.id)
                    val lookupKeys = listOfNotNull(cleanSpId, song.song.id).distinct()
                    runCatching { entryPoint.database().getSpotifyMatches(lookupKeys) }
                        .getOrNull()
                        ?.forEach { match ->
                            if (DownloadFallbackPolicy.isDirectYouTubeId(match.youtubeId)) add(match.youtubeId)
                        }
                }
                addAll(superseded.youtubeIds)
            }
        val hadFallbackBadge =
            DownloadFallbackGuard.hasFallbackBadge(song.song.id, context) ||
                candidateYtIds.any { DownloadFallbackGuard.hasFallbackBadge(it, context) }
        DownloadFallbackGuard.clearBadge(song.song.id, context)
        candidateYtIds.forEach { DownloadFallbackGuard.clearBadge(it, context) }

        val removeYoutubeOnUpgrade = PreferenceStore.get(RemoveYoutubeCopyAfterFlacUpgradeKey) ?: true
        if (removeYoutubeOnUpgrade && candidateYtIds.isNotEmpty()) {
            val completedYt = entryPoint.downloadUtil().completedDownloadIds.value
            for (ytId in candidateYtIds) {
                if (ytId in completedYt || hadFallbackBadge) {
                    runCatching {
                        DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, ytId, false)
                        removedAnySuperseded = true
                        Timber.tag(LOG_TAG).i(
                            "Cópia YouTube removida após upgrade para FLAC: '%s' (ytId=%s)",
                            title,
                            ytId,
                        )
                    }
                }
            }
        }
        if (removedAnySuperseded) {
            ExistingDownloadLookup.refreshCatalog(context)
        }
    }

    /** Duração real do arquivo, ou null quando não dá para ler. */
    private fun durationOf(entry: AudioEntry): Int? =
        if (entry.name.endsWith(".flac", ignoreCase = true)) {
            SupersededCopyRules.durationSec(LibraryCheck.parseStreamInfo(DownloadStorage.readHeader(entry)))
        } else {
            ExistingDownloadLookup.measuredDurationSec(context, entry.uri)
        }

    private fun writeFinal(
        tmp: File,
        out: OutputStream,
        container: String,
        tags: FlacMetadataWriter.Tags,
        cover: ByteArray?,
    ) {
        val bufferedOut = BufferedOutputStream(out, COPY_BUFFER_BYTES)
        tmp.inputStream().buffered(COPY_BUFFER_BYTES).use { input ->
            when (container) {
                "flac" -> FlacMetadataWriter.rewrite(input, bufferedOut, tags, cover)
                else -> input.copyTo(bufferedOut, COPY_BUFFER_BYTES)
            }
        }
        bufferedOut.flush()
    }

    private fun readHeader(open: () -> InputStream?): ByteArray =
        try {
            open()?.use { input ->
                val buf = ByteArray(42)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                buf.copyOf(read)
            } ?: ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
        }

    companion object {
        private const val LOG_TAG = "FlacDownloadWorker"
        private const val COPY_BUFFER_BYTES = 512 * 1024
    }
}

internal fun AlbumFolder.folderKey(): String =
    when (this) {
        is AlbumFolder.Saf -> "saf:${dir.uri}"
        is AlbumFolder.MediaStoreFolder -> "ms:$relativePath"
        is AlbumFolder.FileFolder -> "file:${dir.absolutePath}"
    }
