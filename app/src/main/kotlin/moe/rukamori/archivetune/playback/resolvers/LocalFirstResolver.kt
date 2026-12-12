/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.resolvers

import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.spotify.SPOTIFY_PLACEHOLDER_PREFIX
import moe.rukamori.archivetune.spotify.SpotifyPlaceholders
import timber.log.Timber
import java.io.InterruptedIOException

/**
 * Local-First: toca o FLAC/MP3 já baixado (0 ms de rede, funciona offline), antes de procurar o par no
 * YouTube, a URL em memória ou o cache de streaming.
 *
 * Uma faixa do Spotify pode ter sido baixada como `spotify:<id>` e tocar depois com o ID do YouTube, ou o
 * contrário: os dois IDs são consultados. Nada aqui chama [SpotifyPlaceholders.resolve] nem devolve um
 * `spotify:<id>` para resolver de novo.
 */
internal fun MusicService.resolveLocalFirstDataSpec(
    dataSpec: DataSpec,
    mediaId: String,
): DataSpec? =
    try {
        runBlocking(Dispatchers.IO) {
            val ids = localFirstIds(mediaId)
            val local = findLocalFirstMatch(dataSpec, ids) ?: return@runBlocking null
            Timber.tag("FLAC_PLAYBACK").i(
                "Local-First hit: %s -> %s (%s-bit/%s Hz)",
                mediaId, local.codec, local.bitsPerSample ?: "-", local.sampleRateHz ?: "-",
            )
            // Formato real lido do arquivo, para o selo "FLAC Offline / MP3 320 Offline" no Tocando Agora.
            database.transaction {
                ids.forEach { id -> upsert(local.toFormatEntity(formatIdForSource(id, PlaybackSource.FLAC))) }
            }
            dataSpec.buildUpon().setUri(local.uri).build()
        }
    } catch (e: InterruptedException) {
        throw InterruptedIOException("Local file lookup cancelled").apply { initCause(e) }
    } catch (e: CancellationException) {
        throw InterruptedIOException("Local file lookup cancelled").apply { initCause(e) }
    } catch (e: Exception) {
        Timber.tag("FLAC_PLAYBACK").w(e, "Local-First lookup failed for %s", mediaId)
        null
    }

/** O arquivo local desta faixa falhou ao tocar: a próxima tentativa usa streaming. */
internal fun MusicService.rejectLocalFirstFile(mediaId: String) {
    runCatching { localFirstIds(mediaId) }.getOrDefault(listOf(mediaId)).forEach(LocalAudioIndex::reject)
}

/** [mediaId] primeiro, depois o outro ID da mesma faixa (Spotify -> YouTube ou YouTube -> Spotify). */
private fun MusicService.localFirstIds(mediaId: String): List<String> {
    val counterparts =
        if (SpotifyPlaceholders.isPlaceholder(mediaId)) {
            listOfNotNull(database.getSpotifyMatch(mediaId.removePrefix(SPOTIFY_PLACEHOLDER_PREFIX))?.youtubeId)
        } else {
            database.getSpotifyMatchesByYouTubeIds(listOf(mediaId)).map { SPOTIFY_PLACEHOLDER_PREFIX + it.spotifyId }
        }
    return (listOf(mediaId) + counterparts).distinct()
}

private suspend fun MusicService.findLocalFirstMatch(
    dataSpec: DataSpec,
    ids: List<String>,
): FlacDownloader.LocalAudioMatch? {
    ids.firstNotNullOfOrNull { id -> LocalAudioIndex.known(this, id) }?.let { return it }

    val mediaId = ids.first()
    val scanAlways = currentPlaybackSource == PlaybackSource.FLAC || connectivityManager.activeNetwork == null
    for (id in ids) {
        val song =
            database.getSongByIdBlocking(id)
                ?: SpotifyPlaceholders.metadataFor(id)?.toTransientSong()
                ?: if (id == mediaId) {
                    ((dataSpec.customData as? MediaMetadata) ?: queueMetadataSnapshot[id])?.toTransientSong()
                } else {
                    null
                }
                ?: continue
        // Varrer pastas custa caro: ouvindo o YouTube com rede, só vale para o que foi baixado.
        if (!scanAlways && !SpotifyPlaceholders.isPlaceholder(id) && song.song.dateDownload == null) continue
        LocalAudioIndex.find(
            context = this,
            mediaId = id,
            title = song.song.title,
            artist = song.artistFolderName(),
            album = song.song.albumName.orEmpty(),
        )?.let { return it }
    }
    return null
}

private fun MediaMetadata.toTransientSong(): Song = createTransientSongFromMedia(this)

private fun Song.artistFolderName(): String =
    artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")

private fun FlacDownloader.LocalAudioMatch.toFormatEntity(id: String): FormatEntity =
    FormatEntity(
        id = id,
        itag = 0,
        mimeType = if (codec == "flac") "audio/flac" else "audio/mpeg",
        codecs = codec,
        bitrate = if (codec == "mp3") 320_000 else 0,
        sampleRate = sampleRateHz,
        contentLength = sizeBytes,
        loudnessDb = null,
        playbackUrl = "local_offline",
        bitsPerSample = bitsPerSample,
    )
