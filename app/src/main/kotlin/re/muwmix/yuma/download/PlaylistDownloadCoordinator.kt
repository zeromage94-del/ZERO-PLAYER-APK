package re.muwmix.yuma.download

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.BuildConfig
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistTrackEvent
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File

/** Formato escolhido em "Baixar playlist completa". Só o que a fonte entrega de verdade. */
enum class PlaylistDownloadFormat(val qobuzFormatId: Int?) {
    /** FLAC do Qobuz / Monochrome / Servidor próprio, na qualidade FLAC das configurações (CD / Hi-Res / máxima). */
    FLAC(null),

    /** Alta qualidade 320 kbps: MP3 320 (Qobuz / Custom) ou AAC High / MP3 320 via Monochrome (`q=high`). */
    MP3_320(5),

    /** Áudio do YouTube Music como ele vem (Opus/AAC), sem conversão. */
    YOUTUBE(null),
}

enum class PlaylistDownloadPhase { IDENTIFYING, QUEUED, CANCELLED, FAILED }

/** Metadados mínimos de uma faixa acompanhada pelo painel (cancelamento/nova tentativa individual). */
data class TrackedDownloadMeta(
    val songId: String,
    val title: String,
    val artist: String,
    val album: String,
)

/** Pedido de "baixar playlist" em andamento (ou o último que terminou), por playlist. */
data class PlaylistDownloadJob(
    val playlistId: String,
    val format: PlaylistDownloadFormat,
    val total: Int,
    val processed: Int = 0,
    val notFound: Int = 0,
    val alreadyDownloaded: Int = 0,
    val alreadyQueued: Int = 0,
    /** Músicas que este pedido colocou (ou achou) na fila: o painel acompanha cada uma. */
    val trackedIds: List<String> = emptyList(),
    /** Metadados por songId para exibir nome/cancelar/retentar faixas individuais. */
    val trackedMeta: Map<String, TrackedDownloadMeta> = emptyMap(),
    val phase: PlaylistDownloadPhase = PlaylistDownloadPhase.IDENTIFYING,
    val startedAtMs: Long = SystemClock.elapsedRealtime(),
    /** Lido do disco: [startedAtMs] é a hora em que o app reabriu, não a do pedido. */
    val restored: Boolean = false,
    val firstQueuedAtMs: Long? = null,
    val identifiedAtMs: Long? = null,
)

/**
 * Dono dos pedidos "baixar playlist": roda fora da tela (sair da playlist não cancela mais a
 * identificação pela metade), não deixa o mesmo pedido rodar duas vezes e permite cancelar tudo.
 * Os downloads em si ficam nas filas persistentes (WorkManager / DownloadManager), que sobrevivem
 * a fechar o app; só a identificação vive aqui — se o app morrer no meio, pedir de novo pula o que
 * já foi para a fila ou já foi baixado.
 */
object PlaylistDownloadCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = HashMap<String, Job>()

    private const val STOP_TIMEOUT_MS = 2_000L
    private const val PERSIST_INTERVAL_MS = 1_000L

    private val _jobs = MutableStateFlow<Map<String, PlaylistDownloadJob>>(emptyMap())
    val jobs: StateFlow<Map<String, PlaylistDownloadJob>> = _jobs.asStateFlow()

    @Volatile private var loadedFromDisk = false
    private var loadJob: Job? = null

    /** Restaura pedidos salvos em disco ao reabrir o app (para o painel continuar acompanhando o WorkManager). */
    fun ensureLoaded(context: Context) {
        if (loadedFromDisk) return
        synchronized(this) {
            if (loadedFromDisk) return
            loadedFromDisk = true
            val appContext = context.applicationContext
            loadJob = scope.launch {
                val restored = loadJobsFromDisk(appContext)
                if (restored.isNotEmpty()) {
                    _jobs.update { current -> restored + current }
                }
            }
        }
    }

    private val saver = CoalescedSaver<Context>(scope, PERSIST_INTERVAL_MS) { saveJobsToDisk(it, _jobs.value) }

    private fun persistAsync(appContext: Context) = saver.request(appContext)

    private val announced = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** true uma única vez por pedido feito nesta abertura do app: voltar à playlist não repete o aviso da fila. */
    fun claimAnnouncement(job: PlaylistDownloadJob): Boolean =
        !job.restored && announced.add("${job.playlistId}:${job.startedAtMs}")

    /** false = já tem um pedido identificando esta playlist. */
    fun start(
        context: Context,
        database: MusicDatabase,
        playlistId: String,
        tracks: List<SpotifyTrack>,
        alreadyDownloadedIds: Set<String>,
        format: PlaylistDownloadFormat,
        pendingYoutubeIds: Set<String> = emptySet(),
        playlistTitle: String? = null,
    ): Boolean =
        startSeeds(
            context = context,
            database = database,
            playlistId = playlistId,
            seeds = tracks.map(DownloadTrackSeed::of),
            alreadyDownloadedIds = alreadyDownloadedIds,
            format = format,
            pendingYoutubeIds = pendingYoutubeIds,
            playlistTitle = playlistTitle,
        )

    /**
     * Mesmo fluxo para qualquer origem: playlist do Spotify, playlist do YouTube Music ou álbum.
     * false = já tem um pedido identificando esta playlist.
     */
    @Synchronized
    fun startSeeds(
        context: Context,
        database: MusicDatabase,
        playlistId: String,
        seeds: List<DownloadTrackSeed>,
        alreadyDownloadedIds: Set<String>,
        format: PlaylistDownloadFormat,
        pendingYoutubeIds: Set<String> = emptySet(),
        playlistTitle: String? = null,
    ): Boolean {
        if (running[playlistId]?.isActive == true) return false
        val appContext = context.applicationContext
        DownloadDestinationTracker.recordCollection(
            jobId = playlistId,
            title = playlistTitle.orEmpty(),
            formatLabel = format.shortBadgeLabel(),
        )
        if (BuildConfig.DEBUG) {
            // Medição antes × depois no mesmo APK: o arquivo liga o modo antigo de busca.
            SpotifyPlaybackResolver.legacyBatchForBenchmark = File(appContext.filesDir, "bench_legacy_batch").exists()
        }
        val total = seeds.distinctBy { it.key }.size
        _jobs.update { it + (playlistId to PlaylistDownloadJob(playlistId, format, total)) }
        persistAsync(appContext)
        running[playlistId] = scope.launch {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val result = SpotifyPlaylistDownload.startSeeds(
                    appContext,
                    database,
                    seeds,
                    alreadyDownloadedIds = alreadyDownloadedIds,
                    format = format,
                    pendingYoutubeIds = pendingYoutubeIds,
                ) { event -> onEvent(playlistId, event) }
                val now = SystemClock.elapsedRealtime()
                _jobs.update { map ->
                    val job = map[playlistId] ?: return@update map
                    map + (playlistId to job.copy(phase = PlaylistDownloadPhase.QUEUED, identifiedAtMs = now))
                }
                persistAsync(appContext)
                // Tudo já estava baixado: sem nada para a fila, a tela não mudava e parecia que o toque não fez nada.
                if (result.queued == 0 && result.alreadyQueued == 0 && result.alreadyDownloaded > 0) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appContext,
                            appContext.resources.getQuantityString(
                                R.plurals.playlist_download_all_already_downloaded,
                                result.alreadyDownloaded,
                                result.alreadyDownloaded,
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                val job = _jobs.value[playlistId]
                val rt = Runtime.getRuntime()
                val modeLabel = when {
                    SpotifyPlaybackResolver.legacyBatchForBenchmark -> "legacy"
                    format != PlaylistDownloadFormat.YOUTUBE -> "direct_qobuz"
                    else -> "adaptive"
                }
                Timber.tag("PlaylistBench").i(
                    "playlist=%s format=%s mode=%s tracks=%d identified_ms=%d first_queued_ms=%s " +
                        "queued=%d not_found=%d already_downloaded=%d already_queued=%d ms_per_track=%.0f heap_used_mb=%d",
                    playlistId.takeLast(6), format, modeLabel,
                    total, now - t0, job?.firstQueuedAtMs?.let { (it - t0).toString() } ?: "-",
                    result.queued, result.notFound, result.alreadyDownloaded, result.alreadyQueued,
                    (now - t0).toDouble() / total.coerceAtLeast(1),
                    (rt.totalMemory() - rt.freeMemory()) / 1_048_576,
                )
            } catch (e: CancellationException) {
                _jobs.update { map ->
                    val job = map[playlistId] ?: return@update map
                    map + (playlistId to job.copy(phase = PlaylistDownloadPhase.CANCELLED))
                }
                throw e
            } catch (e: Exception) {
                // Falha na identificação (rede, Spotify, banco): o job não pode ficar preso em IDENTIFYING.
                Timber.tag("PlaylistDownload").e(e, "Playlist download failed while identifying tracks")
                _jobs.update { map ->
                    val job = map[playlistId] ?: return@update map
                    map + (playlistId to job.copy(phase = PlaylistDownloadPhase.FAILED))
                }
                persistAsync(appContext)
            }
        }
        return true
    }

    private fun onEvent(playlistId: String, event: PlaylistTrackEvent) {
        _jobs.update { map ->
            val job = map[playlistId] ?: return@update map
            val processed = job.processed + 1
            val updated = when (event) {
                is PlaylistTrackEvent.Queued -> job.copy(
                    processed = processed,
                    trackedIds = job.trackedIds + event.songId,
                    trackedMeta = job.trackedMeta + (event.songId to TrackedDownloadMeta(event.songId, event.title, event.artist, event.album)),
                    firstQueuedAtMs = job.firstQueuedAtMs ?: SystemClock.elapsedRealtime(),
                )
                is PlaylistTrackEvent.AlreadyQueued -> job.copy(
                    processed = processed,
                    alreadyQueued = job.alreadyQueued + 1,
                    trackedIds = job.trackedIds + event.songId,
                    trackedMeta = job.trackedMeta + (event.songId to TrackedDownloadMeta(event.songId, event.title, event.artist, event.album)),
                )
                is PlaylistTrackEvent.AlreadyDownloaded -> job.copy(processed = processed, alreadyDownloaded = job.alreadyDownloaded + 1)
                is PlaylistTrackEvent.NotFound -> job.copy(processed = processed, notFound = job.notFound + 1)
            }
            map + (playlistId to updated)
        }
    }

    /**
     * Cancela a playlist inteira: para a identificação e tira da fila os downloads que este pedido
     * colocou e que ainda não terminaram. O que já foi baixado fica.
     */
    @Synchronized
    fun cancel(context: Context, playlistId: String, completedYoutubeIds: Set<String> = emptySet()) {
        val identifying = running.remove(playlistId)
        identifying?.cancel()
        if (playlistId !in _jobs.value) return
        val appContext = context.applicationContext
        fun markCancelled() =
            _jobs.update { map ->
                val job = map[playlistId] ?: return@update map
                map + (playlistId to job.copy(phase = PlaylistDownloadPhase.CANCELLED))
            }
        markCancelled()
        persistAsync(appContext)
        scope.launch {
            // A identificação ainda pode colocar algumas faixas na fila enquanto para: a lista do que
            // cancelar só está completa depois dela. Antes essas faixas continuavam baixando.
            if (identifying != null) withTimeoutOrNull(STOP_TIMEOUT_MS) { identifying.join() }
            // Se a playlist foi pedida de novo nesse meio-tempo, a fila já é do pedido novo.
            if (synchronized(this@PlaylistDownloadCoordinator) { running[playlistId]?.isActive == true }) return@launch
            markCancelled()
            val job = _jobs.value[playlistId] ?: return@launch
            persistAsync(appContext)
            val workManager = WorkManager.getInstance(appContext)
            for (id in job.trackedIds) {
                if (job.format == PlaylistDownloadFormat.YOUTUBE) {
                    // Remover um download concluído apagaria a música baixada: só os pendentes saem.
                    if (id in completedYoutubeIds) continue
                    DownloadService.sendRemoveDownload(appContext, ExoDownloadService::class.java, id, false)
                } else {
                    workManager.cancelUniqueWork("flac_download_$id")
                }
            }
        }
    }

    /**
     * Para a identificação de todas as playlists. Só volta depois que elas pararam: uma que ainda
     * estivesse rodando poderia colocar mais músicas na fila logo depois de a fila ser cancelada.
     */
    suspend fun stopIdentifying(context: Context) {
        ensureLoaded(context)
        loadJob?.join()
        val identifying =
            synchronized(this) {
                running.values.filter(Job::isActive).also { running.clear() }
            }
        if (identifying.isEmpty()) return
        identifying.forEach(Job::cancel)
        withTimeoutOrNull(STOP_TIMEOUT_MS) { identifying.joinAll() }
        persistAsync(context.applicationContext)
    }

    /**
     * A fila do Qobuz foi cancelada e o histórico do WorkManager vai ser limpo: as faixas de
     * [finishedIds] passam a contar como já baixadas, senão o painel as mostraria de novo na fila.
     */
    fun onQobuzQueueCancelled(context: Context, finishedIds: Set<String>) =
        updateJobs(context) { job ->
            if (job.format == PlaylistDownloadFormat.YOUTUBE) return@updateJobs job
            val (finished, pending) = job.trackedIds.partition { it in finishedIds }
            job.copy(
                alreadyDownloaded = job.alreadyDownloaded + finished.size,
                trackedIds = pending,
                trackedMeta = job.trackedMeta - finished.toSet(),
                phase = if (pending.isEmpty()) job.phase else PlaylistDownloadPhase.CANCELLED,
            )
        }

    /** As músicas de [cancelledIds] saíram da fila do YouTube Music. */
    fun onYouTubeQueueCancelled(context: Context, cancelledIds: Set<String>) =
        updateJobs(context) { job ->
            if (job.format == PlaylistDownloadFormat.YOUTUBE && job.trackedIds.any { it in cancelledIds }) {
                job.copy(phase = PlaylistDownloadPhase.CANCELLED)
            } else {
                job
            }
        }

    /**
     * Todos os downloads do YouTube Music vão ser apagados: os pedidos deles somem, senão o painel os mostraria
     * na fila para sempre. Dos pedidos do Qobuz saem só as [fallbackIds], que tinham vindo do YouTube Music.
     */
    suspend fun forgetYouTubeDownloads(context: Context, fallbackIds: Set<String>) {
        ensureLoaded(context)
        loadJob?.join()
        val identifying =
            synchronized(this) {
                val ids = _jobs.value.values.filter { it.format == PlaylistDownloadFormat.YOUTUBE }.map { it.playlistId }
                ids.mapNotNull(running::remove).filter(Job::isActive)
            }
        identifying.forEach(Job::cancel)
        withTimeoutOrNull(STOP_TIMEOUT_MS) { identifying.joinAll() }
        _jobs.update { map -> map.filterValues { it.format != PlaylistDownloadFormat.YOUTUBE } }
        updateJobs(context) { job ->
            job.copy(
                trackedIds = job.trackedIds.filterNot { it in fallbackIds },
                trackedMeta = job.trackedMeta - fallbackIds,
            )
        }
        persistAsync(context.applicationContext)
    }

    /** Cancela os pedidos de playlist que têm alguma das [songIds] na fila do YouTube Music. */
    fun cancelYouTubeRequests(context: Context, songIds: Set<String>, completedYoutubeIds: Set<String>) {
        _jobs.value.values
            .filter { job -> job.format == PlaylistDownloadFormat.YOUTUBE && job.trackedIds.any { it in songIds } }
            .forEach { cancel(context, it.playlistId, completedYoutubeIds) }
    }

    /** Músicas canceladas uma a uma: saem do pedido, senão o painel as mostraria na fila para sempre. */
    fun onYouTubeTracksCancelled(context: Context, songIds: Set<String>) =
        updateJobs(context) { job ->
            if (job.format != PlaylistDownloadFormat.YOUTUBE || job.trackedIds.none { it in songIds }) return@updateJobs job
            val remaining = job.trackedIds.filterNot { it in songIds }
            job.copy(
                trackedIds = remaining,
                trackedMeta = job.trackedMeta - songIds,
                phase =
                    if (remaining.isEmpty() && job.phase == PlaylistDownloadPhase.QUEUED) {
                        PlaylistDownloadPhase.CANCELLED
                    } else {
                        job.phase
                    },
            )
        }

    private fun updateJobs(context: Context, transform: (PlaylistDownloadJob) -> PlaylistDownloadJob) {
        val before = _jobs.value
        _jobs.update { map -> map.mapValues { (_, job) -> transform(job) } }
        if (_jobs.value != before) persistAsync(context.applicationContext)
    }

    /** Cancela uma única faixa pendente da playlist (não apaga se já concluiu). */
    fun cancelTrack(context: Context, playlistId: String, songId: String, completedYoutubeIds: Set<String> = emptySet()) {
        val job = _jobs.value[playlistId] ?: return
        val appContext = context.applicationContext
        if (job.format == PlaylistDownloadFormat.YOUTUBE) {
            if (songId !in completedYoutubeIds) {
                DownloadService.sendRemoveDownload(appContext, ExoDownloadService::class.java, songId, false)
                onYouTubeTracksCancelled(appContext, setOf(songId))
            }
        } else {
            FlacDownloader.cancelTrack(appContext, songId)
        }
    }

    /** Reenfileira faixas que falharam neste pedido de playlist. */
    fun retryFailed(context: Context, playlistId: String, failedSongIds: List<String>) {
        val job = _jobs.value[playlistId] ?: return
        if (failedSongIds.isEmpty()) return
        val appContext = context.applicationContext
        if (job.format == PlaylistDownloadFormat.YOUTUBE) {
            for (songId in failedSongIds) {
                val meta = job.trackedMeta[songId] ?: continue
                // Sem isto, uma música marcada como "sem par no YouTube" falhava de novo sem nem procurar.
                SpotifyPlaceholders.clearUnmatched(songId)
                val request = androidx.media3.exoplayer.offline.DownloadRequest
                    .Builder(songId, android.net.Uri.parse(songId))
                    .setCustomCacheKey(songId)
                    .setData(meta.title.toByteArray())
                    .build()
                DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
            }
            return
        }
        scope.launch {
            // A falha guarda o pedido inteiro (ISRC, número da faixa, fallback): sem eles a nova tentativa
            // podia casar outra gravação e gravava o arquivo sem o número da faixa.
            val retried = FlacDownloader.retryFailed(appContext, failedSongIds.toSet())
            for (songId in failedSongIds) {
                // Concluída cujo arquivo sumiu, ou falha que o WorkManager já esqueceu: só há os dados do painel.
                val meta = job.trackedMeta[songId]?.takeIf { songId !in retried } ?: continue
                FlacDownloader.downloadFlac(
                    appContext,
                    meta.songId,
                    meta.title,
                    meta.artist,
                    meta.album,
                    formatId = job.format.qobuzFormatId,
                    replacePending = true,
                    fromBatch = true,
                )
            }
        }
    }

    /** Some com o painel de um pedido que já terminou ou foi cancelado. */
    @Synchronized
    fun dismiss(playlistId: String, context: Context? = null) {
        if (running[playlistId]?.isActive == true) return
        running.remove(playlistId)
        _jobs.update { it - playlistId }
        if (context != null) persistAsync(context.applicationContext)
    }

    private fun jobsFile(appContext: Context): File = File(appContext.filesDir, "playlist_download_jobs.json")

    private fun saveJobsToDisk(appContext: Context, jobs: Map<String, PlaylistDownloadJob>) {
        runCatching {
            val arr = JSONArray()
            for (job in jobs.values) {
                val obj = JSONObject()
                obj.put("playlistId", job.playlistId)
                obj.put("format", job.format.name)
                obj.put("total", job.total)
                obj.put("processed", job.processed)
                obj.put("notFound", job.notFound)
                obj.put("alreadyDownloaded", job.alreadyDownloaded)
                obj.put("alreadyQueued", job.alreadyQueued)
                obj.put("phase", if (job.phase == PlaylistDownloadPhase.IDENTIFYING) PlaylistDownloadPhase.QUEUED.name else job.phase.name)
                val idsArr = JSONArray()
                job.trackedIds.forEach { idsArr.put(it) }
                obj.put("trackedIds", idsArr)
                val metaObj = JSONObject()
                for ((k, v) in job.trackedMeta) {
                    metaObj.put(
                        k,
                        JSONObject()
                            .put("title", v.title)
                            .put("artist", v.artist)
                            .put("album", v.album),
                    )
                }
                obj.put("trackedMeta", metaObj)
                arr.put(obj)
            }
            val target = jobsFile(appContext)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(target)) {
                try {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                } catch (e: Exception) {
                    Timber.tag("PlaylistDownload").e(e, "Failed to persist playlist download jobs to %s", target.absolutePath)
                    runCatching { tmp.delete() }
                }
            }
        }
    }

    private fun loadJobsFromDisk(appContext: Context): Map<String, PlaylistDownloadJob> =
        runCatching {
            val file = jobsFile(appContext)
            if (!file.isFile) return emptyMap()
            val arr = JSONArray(file.readText())
            buildMap {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val pid = obj.getString("playlistId")
                    val fmt = runCatching { PlaylistDownloadFormat.valueOf(obj.getString("format")) }
                        .getOrDefault(PlaylistDownloadFormat.FLAC)
                    val phase = runCatching { PlaylistDownloadPhase.valueOf(obj.getString("phase")) }
                        .getOrDefault(PlaylistDownloadPhase.QUEUED)
                    val idsArr = obj.optJSONArray("trackedIds")
                    val ids = buildList {
                        if (idsArr != null) {
                            for (j in 0 until idsArr.length()) add(idsArr.getString(j))
                        }
                    }
                    val metaObj = obj.optJSONObject("trackedMeta")
                    val meta = buildMap {
                        if (metaObj != null) {
                            val keys = metaObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val m = metaObj.getJSONObject(k)
                                put(k, TrackedDownloadMeta(k, m.optString("title"), m.optString("artist"), m.optString("album")))
                            }
                        }
                    }
                    put(
                        pid,
                        PlaylistDownloadJob(
                            playlistId = pid,
                            format = fmt,
                            total = obj.optInt("total", ids.size),
                            processed = obj.optInt("processed", ids.size),
                            notFound = obj.optInt("notFound", 0),
                            alreadyDownloaded = obj.optInt("alreadyDownloaded", 0),
                            alreadyQueued = obj.optInt("alreadyQueued", 0),
                            trackedIds = ids,
                            trackedMeta = meta,
                            phase = phase,
                            restored = true,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyMap())
}
