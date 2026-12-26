/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.resolvers

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import re.muwmix.yuma.download.AudioEntry
import re.muwmix.yuma.download.DownloadStorage
import re.muwmix.yuma.download.DownloadedTrack
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.LibraryCheck
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

/**
 * Indice do Local-First (mediaId -> arquivo FLAC/MP3 no aparelho).
 *
 * A varredura de pastas (MediaStore/SAF) e cara, entao:
 * - hit: reaproveitado enquanto o arquivo abrir (1 `openFileDescriptor`); se sumiu, sai do indice e re-varre;
 * - miss: lembrado por [MissTtlMs] para nao re-varrer a cada faixa sem arquivo local;
 * - [invalidate] e chamado quando um download FLAC/MP3 termina, para o arquivo novo ser achado na hora;
 * - [remember] grava em disco o arquivo de um download concluido. A pasta usa os nomes do Spotify e a linha
 *   do banco pode ter os do YouTube: sem esse registro a busca por titulo/album nao acha o proprio download.
 */
internal object LocalAudioIndex {
    private const val MissTtlMs = 10 * 60_000L
    private const val PreferencesName = "local_audio_index"
    private const val FieldSeparator = "|"

    private val hits = ConcurrentHashMap<String, FlacDownloader.LocalAudioMatch>()
    private val misses = ConcurrentHashMap<String, Long>()
    private val rejected = ConcurrentHashMap<String, Long>()

    suspend fun find(
        context: Context,
        mediaId: String,
        title: String,
        artist: String,
        album: String,
    ): FlacDownloader.LocalAudioMatch? {
        known(context, mediaId)?.let { return it }
        if (isRecentMiss(mediaId)) return null

        val found = FlacDownloader.findHealthyLocalAudio(context, title = title, artist = artist, album = album)
        if (found != null) {
            hits[mediaId] = found
            misses.remove(mediaId)
        } else {
            misses[mediaId] = SystemClock.elapsedRealtime()
        }
        return found
    }

    /** Arquivo ja conhecido desta faixa (memoria ou registro em disco), sem varrer pastas. */
    fun known(
        context: Context,
        mediaId: String,
    ): FlacDownloader.LocalAudioMatch? {
        hits[mediaId]?.let { hit ->
            if (isReadable(context, hit.uri)) return hit
            hits.remove(mediaId)
        }
        if (isRecentMiss(mediaId)) return null
        val stored = runCatching { decode(preferences(context).getString(mediaId, null)) }.getOrNull() ?: return null
        if (!isReadable(context, stored.uri)) {
            // Arquivo apagado fora do app: o registro morto sai do disco, senão volta a cada abertura.
            forget(context, mediaId)
            return null
        }
        // O registro pode ser de antes de uma copia melhor chegar na pasta (ex.: 16-bit -> 24-bit).
        // Se já é FLAC 24-bit+, pula a varredura de pasta para iniciar a faixa em 0 ms.
        val better =
            if (stored.codec == "flac" && (stored.bitsPerSample ?: 0) >= 24) {
                null
            } else {
                runCatching { FlacDownloader.betterCopyBeside(context, stored) }
                    .onFailure { Timber.tag("FLAC_PLAYBACK").w(it, "Could not look for a better copy of %s", mediaId) }
                    .getOrNull()
            }
        if (better != null) preferences(context).edit().putString(mediaId, encode(better)).apply()
        return (better ?: stored).also { hits[mediaId] = it }
    }

    /** Pré-aquece o índice em memória quando a URI já é conhecida (ex.: lista de Downloads FLAC). */
    fun warm(
        mediaId: String,
        match: FlacDownloader.LocalAudioMatch,
    ) {
        if (mediaId.isBlank()) return
        hits[mediaId] = match
        misses.remove(mediaId)
    }

    /** Registra o arquivo de um download concluido, com os mesmos nomes usados para gravar a pasta. */
    suspend fun remember(
        context: Context,
        mediaId: String,
        title: String,
        artist: String,
        album: String,
    ) {
        try {
            val found =
                FlacDownloader.findHealthyLocalAudio(context, title = title, artist = artist, album = album) ?: return
            hits[mediaId] = found
            misses.remove(mediaId)
            preferences(context).edit().putString(mediaId, encode(found)).apply()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // O arquivo já está salvo: sem o registro, a busca por título continua valendo.
            Timber.tag("FLAC_PLAYBACK").w(e, "Could not register the local file of %s", mediaId)
        }
    }

    /** Arquivo da mesma musica baixada com outro ID ou album: vale se ainda abre e esta inteiro. */
    fun adopt(
        context: Context,
        mediaId: String,
        track: DownloadedTrack,
    ): FlacDownloader.LocalAudioMatch? {
        val uri = track.uri ?: return null
        if (isRecent(rejected[mediaId])) return null
        val header =
            DownloadStorage.readHeader(
                AudioEntry(track.title, track.sizeBytes, uri) { context.contentResolver.openInputStream(uri) },
            )
        val found =
            if (track.codec == "flac") {
                val info = LibraryCheck.parseStreamInfo(header)?.takeIf { LibraryCheck.isHealthy(track.sizeBytes, header) } ?: return null
                FlacDownloader.LocalAudioMatch(uri, "flac", info.bitsPerSample, info.sampleRate, track.sizeBytes)
            } else {
                if (header.isEmpty() || track.sizeBytes < LibraryCheck.MIN_AUDIO_BYTES) return null
                FlacDownloader.LocalAudioMatch(uri, track.codec ?: "mp3", null, 44100, track.sizeBytes)
            }
        hits[mediaId] = found
        misses.remove(mediaId)
        runCatching { preferences(context).edit().putString(mediaId, encode(found)).apply() }
        return found
    }

    /** O arquivo abriu mas nao tocou: usa streaming por [MissTtlMs] em vez de repetir o mesmo erro. */
    fun reject(mediaId: String) {
        if (hits.remove(mediaId) == null) return
        val now = SystemClock.elapsedRealtime()
        misses[mediaId] = now
        rejected[mediaId] = now
    }

    /** As copias em [kept] (URI antigo -> arquivo que fica) vao ser apagadas: as musicas passam para o que fica. */
    fun redirect(
        context: Context,
        kept: Map<String, FlacDownloader.LocalAudioMatch>,
    ) {
        val preferences = preferences(context)
        val editor = preferences.edit()
        for ((mediaId, value) in preferences.all) {
            val uri = decode(value as? String)?.uri?.toString() ?: continue
            kept[uri]?.let { editor.putString(mediaId, encode(it)) }
        }
        editor.apply()
        hits.entries.forEach { entry -> kept[entry.value.uri.toString()]?.let { hits[entry.key] = it } }
    }

    fun invalidate() {
        misses.clear()
    }

    /** O arquivo desta faixa sumiu (apagado fora do app ou `ENOENT` ao tocar): esquece memória e disco. */
    fun forget(
        context: Context,
        mediaId: String,
    ) {
        hits.remove(mediaId)
        runCatching { preferences(context).edit().remove(mediaId).apply() }
    }

    /** Consulta rápida em memória/preferências sem abrir descritores de arquivo nem varrer pastas. */
    fun peekStored(
        context: Context,
        mediaId: String,
    ): FlacDownloader.LocalAudioMatch? {
        hits[mediaId]?.let { return it }
        return runCatching { decode(preferences(context).getString(mediaId, null)) }.getOrNull()
    }

    /** Tira do índice (memória e disco) todo arquivo que não abre mais. Devolve quantos saíram. */
    fun purgeMissing(
        context: Context,
        existingMediaStoreIds: Set<Long>? = null,
    ): Int {
        fun uriExistsFast(uri: Uri): Boolean {
            if (existingMediaStoreIds != null && uri.authority == android.provider.MediaStore.AUTHORITY) {
                val id = runCatching { android.content.ContentUris.parseId(uri) }.getOrNull()
                if (id != null && id >= 0L) return id in existingMediaStoreIds
            }
            return isReadable(context, uri)
        }
        var removed = 0
        hits.entries.removeIf { entry -> !uriExistsFast(entry.value.uri).also { if (!it) removed++ } }
        val preferences = preferences(context)
        val dead =
            preferences.all.mapNotNull { (mediaId, value) ->
                val uri = decode(value as? String)?.uri ?: return@mapNotNull mediaId
                mediaId.takeUnless { uriExistsFast(uri) }
            }
        if (dead.isNotEmpty()) {
            val editor = preferences.edit()
            dead.forEach { editor.remove(it); hits.remove(it) }
            editor.apply()
            removed += dead.size
        }
        if (removed > 0) misses.clear()
        return removed
    }

    internal fun encode(match: FlacDownloader.LocalAudioMatch): String =
        listOf(match.codec, match.bitsPerSample ?: "", match.sampleRateHz ?: "", match.sizeBytes, match.uri)
            .joinToString(FieldSeparator)

    internal fun decode(value: String?): FlacDownloader.LocalAudioMatch? {
        val fields = value?.split(FieldSeparator, limit = 5)?.takeIf { it.size == 5 } ?: return null
        return FlacDownloader.LocalAudioMatch(
            uri = Uri.parse(fields[4]),
            codec = fields[0],
            bitsPerSample = fields[1].toIntOrNull(),
            sampleRateHz = fields[2].toIntOrNull(),
            sizeBytes = fields[3].toLongOrNull() ?: return null,
        )
    }

    private fun isRecentMiss(mediaId: String): Boolean = isRecent(misses[mediaId])

    private fun isRecent(at: Long?): Boolean = at != null && SystemClock.elapsedRealtime() - at < MissTtlMs

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)

    private fun isReadable(context: Context, uri: Uri): Boolean =
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
}
