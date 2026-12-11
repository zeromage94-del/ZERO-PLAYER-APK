/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.resolvers

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import moe.rukamori.archivetune.download.FlacDownloader
import java.util.concurrent.ConcurrentHashMap

/**
 * Indice em memoria do Local-First (mediaId -> arquivo FLAC/MP3 no aparelho).
 *
 * A varredura de pastas (MediaStore/SAF) e cara, entao:
 * - hit: reaproveitado enquanto o arquivo abrir (1 `openFileDescriptor`); se sumiu, sai do indice e re-varre;
 * - miss: lembrado por [MissTtlMs] para nao re-varrer a cada faixa sem arquivo local;
 * - [invalidate] e chamado quando um download FLAC/MP3 termina, para o arquivo novo ser achado na hora.
 */
internal object LocalAudioIndex {
    private const val MissTtlMs = 10 * 60_000L

    private val hits = ConcurrentHashMap<String, FlacDownloader.LocalAudioMatch>()
    private val misses = ConcurrentHashMap<String, Long>()

    suspend fun find(
        context: Context,
        mediaId: String,
        title: String,
        artist: String,
        album: String,
    ): FlacDownloader.LocalAudioMatch? {
        hits[mediaId]?.let { hit ->
            if (isReadable(context, hit.uri)) return hit
            hits.remove(mediaId)
        }
        val missAt = misses[mediaId]
        if (missAt != null && SystemClock.elapsedRealtime() - missAt < MissTtlMs) return null

        val found = FlacDownloader.findHealthyLocalAudio(context, title = title, artist = artist, album = album)
        if (found != null) {
            hits[mediaId] = found
            misses.remove(mediaId)
        } else {
            misses[mediaId] = SystemClock.elapsedRealtime()
        }
        return found
    }

    fun invalidate() {
        misses.clear()
    }

    private fun isReadable(context: Context, uri: Uri): Boolean =
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
}
