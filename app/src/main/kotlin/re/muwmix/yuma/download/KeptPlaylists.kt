package re.muwmix.yuma.download

import android.content.Context
import android.util.AtomicFile
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.spotify.SpotifySync
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.menu.loadSpotifyPlaylistTracks
import re.muwmix.yuma.ui.screens.playlist.download.pendingYoutubeIds
import re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistTrackEvent
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import re.muwmix.yuma.ui.screens.playlist.spotify.availableDownloadBytes
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import timber.log.Timber
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Uma playlist do Spotify que o usuário quer manter baixada. [known] são as faixas que já passaram por aqui: só o
 * que entrar depois é baixado, e uma música que o usuário apagou do aparelho não volta sozinha.
 */
data class KeptPlaylist(
    val id: String,
    val name: String,
    val format: PlaylistDownloadFormat,
    val known: Set<String>,
)

/**
 * Playlists do Spotify mantidas baixadas: o que o usuário acrescenta a elas no Spotify é baixado sozinho, só no
 * Wi-Fi e com limite por vez. Nada é apagado aqui: uma faixa que saiu da playlist fica até o usuário apagá-la.
 *
 * Ideia do Meld (GPL-3.0), https://github.com/FrancescoGrazioso/Meld
 */
object KeptPlaylists {
    /** Músicas novas por playlist em cada passada; o resto vem na próxima. */
    const val MAX_PER_ROUND = 50

    private const val FILE = "kept_playlists.json"
    private const val PERIODIC_WORK = "kept_playlists"
    private const val NOW_WORK = "kept_playlists_now"
    private const val HOURS_BETWEEN_ROUNDS = 12L

    private val lock = Mutex()
    private var loaded = false
    private val _playlists = MutableStateFlow<Map<String, KeptPlaylist>>(emptyMap())
    val playlists: StateFlow<Map<String, KeptPlaylist>> = _playlists.asStateFlow()

    suspend fun load(context: Context) = change(context) { it }

    suspend fun keep(
        context: Context,
        playlist: KeptPlaylist,
    ) {
        change(context) { it + (playlist.id to playlist) }
        schedule(context)
    }

    suspend fun forget(
        context: Context,
        id: String,
    ) {
        change(context) { it - id }
        if (_playlists.value.isEmpty()) WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    internal suspend fun remember(
        context: Context,
        id: String,
        trackIds: Collection<String>,
    ) = change(context) { all -> all[id]?.let { all + (id to it.copy(known = it.known + trackIds)) } ?: all }

    /** A playlist aberta tem faixas novas: não espera a passada seguinte (o Wi-Fi continua sendo exigido). */
    fun updateNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<KeptPlaylistsWorker>().setConstraints(constraints()).build(),
        )
    }

    private fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<KeptPlaylistsWorker>(HOURS_BETWEEN_ROUNDS, TimeUnit.HOURS).setConstraints(constraints()).build(),
        )
    }

    private fun constraints() =
        Constraints
            .Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .build()

    /** As novas mais recentes primeiro na escolha: o Spotify põe o que é acrescentado no fim da playlist. */
    internal fun newTracks(
        tracks: List<SpotifyTrack>,
        known: Set<String>,
        limit: Int = MAX_PER_ROUND,
    ): List<SpotifyTrack> = tracks.filter { it.id.isNotBlank() && it.id !in known }.distinctBy { it.id }.takeLast(limit)

    private suspend fun change(
        context: Context,
        edit: (Map<String, KeptPlaylist>) -> Map<String, KeptPlaylist>,
    ) = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = AtomicFile(File(context.applicationContext.filesDir, FILE))
            if (!loaded) {
                _playlists.value = if (file.baseFile.exists()) decode(file.readFully().decodeToString()) else emptyMap()
                loaded = true
            }
            val before = _playlists.value
            val after = edit(before)
            if (after != before) {
                val stream = file.startWrite()
                try {
                    stream.write(encode(after).encodeToByteArray())
                    file.finishWrite(stream)
                } catch (e: java.io.IOException) {
                    file.failWrite(stream)
                    throw e
                }
                _playlists.value = after
            }
        }
    }

    internal fun encode(playlists: Map<String, KeptPlaylist>): String =
        JSONArray()
            .apply {
                playlists.values.forEach {
                    put(JSONObject().put("id", it.id).put("name", it.name).put("format", it.format.name).put("known", JSONArray(it.known)))
                }
            }.toString()

    internal fun decode(text: String): Map<String, KeptPlaylist> =
        try {
            val array = JSONArray(text)
            (0 until array.length())
                .map { array.getJSONObject(it) }
                .map { item ->
                    val known = item.getJSONArray("known")
                    KeptPlaylist(
                        id = item.getString("id"),
                        name = item.getString("name"),
                        format = PlaylistDownloadFormat.valueOf(item.getString("format")),
                        known = (0 until known.length()).mapTo(LinkedHashSet()) { known.getString(it) },
                    )
                }.associateBy { it.id }
        } catch (e: org.json.JSONException) {
            Timber.w(e, "Kept playlists file is damaged")
            emptyMap()
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "Kept playlists file has an unknown format")
            emptyMap()
        }
}

class KeptPlaylistsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        round.withLock {
            KeptPlaylists.load(applicationContext)
            val kept = KeptPlaylists.playlists.value.values
            // Sem conta do Spotify (ou sem resposta) tenta na próxima passada, em vez de insistir em segundo plano.
            if (kept.isEmpty() || !SpotifySync.ensureToken(applicationContext)) return Result.success()
            for (playlist in kept) {
                try {
                    update(playlist)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Kept playlist not updated")
                }
            }
            awaitYoutubeDownloads()
            Result.success()
        }

    /**
     * Os downloads do YouTube correm dentro do app, e o Android o congela segundos depois de esta tarefa terminar: ela
     * só termina com eles. O que não couber no tempo da tarefa continua na próxima passada ou com o app aberto.
     */
    private suspend fun awaitYoutubeDownloads() {
        val downloads = entryPoint.downloadUtil()
        val waiting = queuedOnYoutube + downloads.pendingYoutubeIds()
        if (waiting.isEmpty()) return
        // Quem solta a fila normalmente é o serviço de download, que não pode ser iniciado daqui.
        downloads.downloadManager.resumeDownloads()
        val finished =
            withTimeoutOrNull(MAX_WAIT_MS) {
                downloads.downloads.first { all -> waiting.all { id -> all[id]?.isTerminalState == true } }
            }
        Timber.i("Kept playlists: %d YouTube downloads, all finished: %b", waiting.size, finished != null)
    }

    private val entryPoint by lazy { EntryPointAccessors.fromApplication(applicationContext, FlacDownloaderEntryPoint::class.java) }
    private val queuedOnYoutube = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun addYoutubeDownload(request: DownloadRequest) {
        queuedOnYoutube += request.id
        entryPoint.downloadUtil().downloadManager.addDownload(request)
    }

    private suspend fun update(playlist: KeptPlaylist) {
        val new = KeptPlaylists.newTracks(loadSpotifyPlaylistTracks(playlist.id), playlist.known)
        if (new.isEmpty()) return
        val quality = applicationContext.dataStore.getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name).toEnum(FlacQuality.HI_RES)
        val needed = PlaylistDownloadProgressCalculator.estimatePlaylistBytes(new.size, playlist.format, quality)
        val free = availableDownloadBytes(applicationContext)
        if (free != null && free - needed < FREE_SPACE_RESERVE) {
            Timber.i("Kept playlist waits: %d new songs, not enough space", new.size)
            return
        }
        val downloads = entryPoint.downloadUtil()
        val notFound = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val result =
            SpotifyPlaylistDownload.start(
                context = applicationContext,
                database = entryPoint.database(),
                tracks = new,
                alreadyDownloadedIds = downloads.completedDownloadIds.value,
                format = playlist.format,
                pendingYoutubeIds = downloads.pendingYoutubeIds(),
                wifiOnly = true,
                addYoutubeDownload = ::addYoutubeDownload,
            ) { if (it is PlaylistTrackEvent.NotFound) notFound += it.title }
        // O que não foi achado agora (rede, música nova demais) é tentado de novo na próxima passada.
        KeptPlaylists.remember(applicationContext, playlist.id, new.filter { it.name !in notFound }.map { it.id })
        Timber.i("Kept playlist: %d new songs, %d queued, %d not found", new.size, result.queued, result.notFound)
    }

    private companion object {
        const val FREE_SPACE_RESERVE = 1L shl 30

        /** O Android encerra uma tarefa em 10 minutos. */
        const val MAX_WAIT_MS = 8 * 60_000L
        val round = Mutex()
    }
}
