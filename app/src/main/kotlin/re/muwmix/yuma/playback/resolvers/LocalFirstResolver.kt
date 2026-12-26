/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.resolvers

import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadedTrack
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.mimeForCodec
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.crossfade.isSourceFullyCached
import re.muwmix.yuma.playback.crossfade.isTrackFullyCached
import re.muwmix.yuma.spotify.SPOTIFY_PLACEHOLDER_PREFIX
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import timber.log.Timber
import java.io.InterruptedIOException

/** Marca, no formato da faixa, que o som vem de um arquivo do aparelho. */
internal const val LOCAL_FILE_PLAYBACK_URL = "local_offline"

/** Procurar a música entre as baixadas é rápido; se demorar, toca por streaming em vez de travar. */
private const val LookupWaitMs = 3_500L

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
            // Só abre o arquivo para ler ReplayGain quando a normalização de volume estiver ativa;
            // em Pure Audio / sem normalização evita um openInputStream extra antes do ExoPlayer iniciar.
            val alignedLoudnessDb =
                if (audioNormalizationEnabled && local.codec.equals("flac", ignoreCase = true)) {
                    runCatching {
                        contentResolver.openInputStream(local.uri)?.use { stream ->
                            re.muwmix.yuma.download.FlacMetadataWriter.readReplayGainTrackDb(stream)
                                ?.let { re.muwmix.yuma.download.FlacMetadataWriter.replayGainToYoutubeLoudnessDb(it).toDouble() }
                        }
                    }.getOrNull()
                } else {
                    null
                }
            // Formato real lido do arquivo, para o selo "FLAC Offline / MP3 320 Offline" no Tocando Agora.
            database.transaction {
                ids.forEach { id ->
                    val format = local.toFormatEntity(formatIdForSource(id, PlaybackSource.FLAC), alignedLoudnessDb)
                    upsert(format)
                    if (alignedLoudnessDb != null && audioNormalizationEnabled) {
                        re.muwmix.yuma.playback.audio.audioNormalizationFactorCache[id] =
                            calculateAudioNormalizationFactor(format, normalizeAudio = true)
                    }
                }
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

/**
 * O arquivo local desta faixa não existe mais (`ENOENT`, apagado fora do app): sai do índice em
 * memória e em disco, para a próxima tentativa ir direto ao streaming sem travar a fila.
 */
internal fun MusicService.forgetMissingLocalFirstFile(mediaId: String) {
    val ids = runCatching { localFirstIds(mediaId) }.getOrDefault(listOf(mediaId))
    ids.forEach { LocalAudioIndex.forget(this, it) }
    ids.forEach(LocalAudioIndex::reject)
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
    val songs = ids.mapNotNull { id -> localFirstSong(dataSpec, id, isPlaying = id == mediaId)?.let { id to it } }
    for ((id, song) in songs) {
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
    // Mesma música baixada com outro ID, em outro álbum ou por outra playlist.
    return songs.firstNotNullOfOrNull { (id, song) ->
        downloadedTrack(id, song) { it.uri != null }?.let { LocalAudioIndex.adopt(this, mediaId, it) }
    }
}

private fun MusicService.localFirstSong(
    dataSpec: DataSpec,
    id: String,
    isPlaying: Boolean,
): Song? =
    database.getSongByIdBlocking(id)
        ?: SpotifyPlaceholders.metadataFor(id)?.toTransientSong()
        ?: if (isPlaying) {
            ((dataSpec.customData as? MediaMetadata) ?: queueMetadataSnapshot[id])?.toTransientSong()
        } else {
            null
        }

private suspend fun MusicService.downloadedTrack(
    id: String,
    song: Song,
    accept: (DownloadedTrack) -> Boolean,
): DownloadedTrack? {
    val tracks = withTimeoutOrNull(LookupWaitMs) { downloadedTrackCatalog.get().current() } ?: return null
    val title = song.song.title
    val artist = song.artistFolderName()
    tracks.find(title, artist, song.song.duration, song.song.albumName, accept)?.let { return it }
    // Resultados da Busca do YouTube muitas vezes vêm sem duração/álbum ou com introdução de clipe:
    // usa o casamento por título+versão+artista para tocar o FLAC baixado em vez de streaming do YouTube.
    return tracks.findBestByTitleAndArtist(
        title = title,
        artist = artist,
        durationSec = song.song.duration.takeIf { it > 0 },
        album = song.song.albumName,
        accept = accept,
    )
}

/** ID do YouTube com que esta música já foi baixada, quando não é o que vai tocar. */
internal fun MusicService.downloadedYouTubeIdFor(
    dataSpec: DataSpec,
    mediaId: String,
): String? =
    try {
        runBlocking(Dispatchers.IO) {
            if (isTrackFullyCached(mediaId)) return@runBlocking null
            localFirstIds(mediaId)
                .firstNotNullOfOrNull { id -> localFirstSong(dataSpec, id, isPlaying = id == mediaId)?.let { id to it } }
                ?.let { (id, song) -> downloadedTrack(id, song) { track -> track.youtubeId?.let { isSourceFullyCached(it, PlaybackSource.YT_MUSIC) } == true } }
                ?.youtubeId
                ?.takeIf { it != mediaId }
        }
    } catch (e: InterruptedException) {
        throw InterruptedIOException("Download lookup cancelled").apply { initCause(e) }
    } catch (e: CancellationException) {
        throw InterruptedIOException("Download lookup cancelled").apply { initCause(e) }
    } catch (e: Exception) {
        Timber.tag("FLAC_PLAYBACK").w(e, "Download lookup failed for %s", mediaId)
        null
    }

private fun MediaMetadata.toTransientSong(): Song = createTransientSongFromMedia(this)

private fun Song.artistFolderName(): String =
    artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")

private fun FlacDownloader.LocalAudioMatch.toFormatEntity(
    id: String,
    loudnessDb: Double? = null,
): FormatEntity =
    FormatEntity(
        id = id,
        itag = 0,
        mimeType = mimeForCodec(codec),
        codecs = codec,
        // A taxa real só é conhecida ao tocar; anotar 320 kbps em todo MP3 mostrava uma qualidade que ele pode não ter.
        bitrate = 0,
        sampleRate = sampleRateHz,
        contentLength = sizeBytes,
        loudnessDb = loudnessDb,
        playbackUrl = LOCAL_FILE_PLAYBACK_URL,
        bitsPerSample = bitsPerSample,
    )
