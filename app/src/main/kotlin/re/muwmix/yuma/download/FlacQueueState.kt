/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

/** Metadados de uma faixa na fila FLAC para exibição expansível, pausa e retomada. */
data class FlacQueueTrackSpec(
    val songId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val formatId: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val allowFallback: Boolean = true,
    val isrc: String? = null,
    val queuedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Estado em memória + persistência leve da fila FLAC (WorkManager):
 * - Guarda título/artista das faixas enfileiradas para a lista expansível da aba "Em andamento";
 * - Permite pausar/retomar a fila FLAC preservando arquivos `.part` no disco;
 * - Guarda IDs de falhas dispensadas manualmente pelo usuário na UI.
 */
object FlacQueueState {
    private const val PREFS_NAME = "flac_queue_state"
    private const val KEY_PAUSED_SPECS = "paused_specs"

    private val specsById = ConcurrentHashMap<String, FlacQueueTrackSpec>()
    private val _pausedSpecs = MutableStateFlow<List<FlacQueueTrackSpec>>(emptyList())
    val pausedSpecs: StateFlow<List<FlacQueueTrackSpec>> = _pausedSpecs.asStateFlow()

    private val _dismissedFailedIds = MutableStateFlow<Set<String>>(emptySet())
    val dismissedFailedIds: StateFlow<Set<String>> = _dismissedFailedIds.asStateFlow()

    @Volatile
    private var hydrated = false

    fun ensureLoaded(context: Context) {
        if (hydrated) return
        synchronized(this) {
            if (hydrated) return
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PAUSED_SPECS, null)
            val parsed = parseSpecs(raw)
            _pausedSpecs.value = parsed
            parsed.forEach { specsById[it.songId] = it }
            hydrated = true
        }
    }

    fun registerEnqueued(spec: FlacQueueTrackSpec) {
        specsById[spec.songId] = spec
        if (spec.songId in _dismissedFailedIds.value) {
            _dismissedFailedIds.value = _dismissedFailedIds.value - spec.songId
        }
        val currentPaused = _pausedSpecs.value
        if (currentPaused.any { it.songId == spec.songId }) {
            _pausedSpecs.value = currentPaused.filterNot { it.songId == spec.songId }
        }
    }

    fun specFor(songId: String): FlacQueueTrackSpec? = specsById[songId]

    fun isPausedFor(songId: String?): Boolean {
        if (songId.isNullOrBlank()) return false
        return _pausedSpecs.value.any { it.songId == songId }
    }

    fun markFinished(songId: String?) {
        if (songId.isNullOrBlank()) return
        specsById.remove(songId)
    }

    fun dismissFailed(songId: String) {
        if (songId.isBlank()) return
        _dismissedFailedIds.value = _dismissedFailedIds.value + songId
    }

    fun clearDismissed(songIds: Collection<String>? = null) {
        _dismissedFailedIds.value =
            if (songIds == null) emptySet() else _dismissedFailedIds.value - songIds.toSet()
    }

    /** Pausa todas as faixas FLAC pendentes/em execução, preservando `.part` para retomada real. */
    suspend fun pauseQueue(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        ensureLoaded(app)
        val wm = WorkManager.getInstance(app)
        val query =
            WorkQuery.Builder
                .fromTags(listOf(FlacDownloader.TAG))
                .addStates(listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED))
                .build()
        val activeInfos = runCatching { wm.getWorkInfos(query).get() }.getOrDefault(emptyList())
        if (activeInfos.isEmpty()) return@withContext

        val db = runCatching {
            EntryPointAccessors.fromApplication(app, FlacDownloaderEntryPoint::class.java).database()
        }.getOrNull()

        val captured = LinkedHashMap<String, FlacQueueTrackSpec>()
        _pausedSpecs.value.forEach { captured[it.songId] = it }

        for (info in activeInfos) {
            val songId =
                info.tags
                    .firstOrNull { it.startsWith(FlacDownloader.SONG_TAG_PREFIX) }
                    ?.removePrefix(FlacDownloader.SONG_TAG_PREFIX)
                    ?: continue
            val existing = specsById[songId]
            val spec =
                existing ?: run {
                    val progTitle = info.progress.getString("title").orEmpty()
                    val progArtist = info.progress.getString("artist").orEmpty()
                    val song = runCatching { db?.song(songId)?.first() }.getOrNull()
                    val title = progTitle.ifBlank { song?.song?.title.orEmpty() }
                    val artist =
                        progArtist.ifBlank {
                            song?.artists?.joinToString(", ") { it.name }.orEmpty()
                        }
                    val album = song?.album?.title ?: song?.song?.albumName.orEmpty()
                    if (title.isBlank()) return@run null
                    FlacQueueTrackSpec(
                        songId = songId,
                        title = title,
                        artist = artist,
                        album = album,
                        isrc = song?.song?.isrc,
                    )
                }
            if (spec != null) {
                captured[songId] = spec
                specsById[songId] = spec
            }
        }

        val pausedList = captured.values.toList()
        _pausedSpecs.value = pausedList
        persistPaused(app, pausedList)

        // Cancela os trabalhos depois de registrar como pausados para que FlacDownloadWorker preserve o `.part`.
        captured.keys.forEach { songId ->
            wm.cancelUniqueWork("flac_download_$songId")
        }
    }

    /** Retoma a fila FLAC pausada reenfileirando cada faixa salva. */
    suspend fun resumeQueue(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        ensureLoaded(app)
        val toResume = _pausedSpecs.value
        _pausedSpecs.value = emptyList()
        persistPaused(app, emptyList())
        toResume.forEach { spec ->
            FlacDownloader.downloadFlac(
                context = app,
                songId = spec.songId,
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                formatId = spec.formatId,
                trackNumber = spec.trackNumber,
                discNumber = spec.discNumber,
                replacePending = true,
                allowFallback = spec.allowFallback,
                fromBatch = true,
                isrc = spec.isrc,
            )
        }
    }

    /** Remove uma faixa individual da fila ativa e da lista pausada. */
    fun removeTrack(context: Context, songId: String) {
        val app = context.applicationContext
        specsById.remove(songId)
        val remaining = _pausedSpecs.value.filterNot { it.songId == songId }
        if (remaining.size != _pausedSpecs.value.size) {
            _pausedSpecs.value = remaining
            persistPaused(app, remaining)
        }
    }

    /** Limpa toda a fila pausada (usado ao cancelar toda a fila FLAC). */
    fun clearPaused(context: Context) {
        val app = context.applicationContext
        _pausedSpecs.value = emptyList()
        persistPaused(app, emptyList())
    }

    private fun persistPaused(context: Context, specs: List<FlacQueueTrackSpec>) {
        runCatching {
            val array = JSONArray()
            specs.forEach { s ->
                array.put(
                    JSONObject().apply {
                        put("songId", s.songId)
                        put("title", s.title)
                        put("artist", s.artist)
                        put("album", s.album)
                        if (s.formatId != null) put("formatId", s.formatId)
                        if (s.trackNumber != null) put("trackNumber", s.trackNumber)
                        if (s.discNumber != null) put("discNumber", s.discNumber)
                        put("allowFallback", s.allowFallback)
                        if (!s.isrc.isNullOrBlank()) put("isrc", s.isrc)
                        put("queuedAtMs", s.queuedAtMs)
                    },
                )
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PAUSED_SPECS, if (specs.isEmpty()) null else array.toString())
                .apply()
        }.onFailure { Timber.tag("FlacQueueState").w(it, "Could not persist paused FLAC queue") }
    }

    private fun parseSpecs(raw: String?): List<FlacQueueTrackSpec> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val songId = obj.optString("songId").takeIf(String::isNotBlank) ?: continue
                    val title = obj.optString("title").takeIf(String::isNotBlank) ?: continue
                    add(
                        FlacQueueTrackSpec(
                            songId = songId,
                            title = title,
                            artist = obj.optString("artist"),
                            album = obj.optString("album"),
                            formatId = if (obj.has("formatId")) obj.optInt("formatId") else null,
                            trackNumber = if (obj.has("trackNumber")) obj.optInt("trackNumber") else null,
                            discNumber = if (obj.has("discNumber")) obj.optInt("discNumber") else null,
                            allowFallback = obj.optBoolean("allowFallback", true),
                            isrc = obj.optString("isrc").takeIf(String::isNotBlank),
                            queuedAtMs = obj.optLong("queuedAtMs", System.currentTimeMillis()),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
