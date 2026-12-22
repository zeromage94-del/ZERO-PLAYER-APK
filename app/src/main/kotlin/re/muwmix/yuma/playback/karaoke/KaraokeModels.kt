package re.muwmix.yuma.playback.karaoke

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

enum class KaraokeModel(
    internal val fileName: String,
    internal val size: Long,
    internal val sha256: String,
) {
    /** MDX-Net do KUIELab (MIT), na placa gráfica. */
    QUALITY(
        "kuielab_a_vocals_96_parts.bin",
        14_905_600L,
        "85cd4ad914b4ae065177a87c2225c49c6b5d7b634e8060cb95ceb653bf9c8ab9",
    ),

    /** Spleeter da Deezer (MIT), no processador: qualquer celular roda, e sobra um pouco da banda na voz. */
    LIGHT(
        "spleeter_2stems_128.bin",
        39_339_964L,
        "170273945af2a6398717797e0ca900e95875ccf3ae0b874816e67038632eb0c3",
    ),
}

sealed interface KaraokeState {
    data object Off : KaraokeState

    data class Downloading(
        val progress: Float,
    ) : KaraokeState

    data object Loading : KaraokeState

    data object Ready : KaraokeState

    data object DownloadFailed : KaraokeState

    /** O modelo não roda neste aparelho. */
    data object Unsupported : KaraokeState
}

/**
 * Baixa (uma vez) e carrega o modelo que separa a voz, só enquanto o karaokê está ligado.
 *
 * Os modelos são os convertidos e publicados pelo Square (GPL-3.0, https://github.com/Lelonio/Square).
 */
@Singleton
class KaraokeModels @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val directory get() = File(context.filesDir, "karaoke")
    private val loading = Mutex()
    private var job: Job? = null
    private var wanted: KaraokeModel? = null

    private val _state = MutableStateFlow<KaraokeState>(KaraokeState.Off)
    val state: StateFlow<KaraokeState> = _state.asStateFlow()

    @Volatile
    internal var current: SharedVocalNet? = null
        private set

    /** [model] null desliga e devolve a memória. */
    @Synchronized
    fun use(model: KaraokeModel?) {
        if (model == wanted && job?.isActive == true) return
        if (model != null && model == wanted && current != null) return
        wanted = model
        job?.cancel()
        job = scope.launch {
            // Um carregamento por vez: cada cópia do modelo na placa gráfica ocupa centenas de MB.
            loading.withLock {
                val old = current
                current = null
                old?.close()
                if (model == null) {
                    _state.value = KaraokeState.Off
                } else {
                    load(model, coroutineContext)
                }
            }
        }
    }

    private fun load(
        model: KaraokeModel,
        coroutineContext: CoroutineContext,
    ) {
        try {
            val file = File(directory, model.fileName)
            if (file.length() != model.size) download(model, file, coroutineContext)
            _state.value = KaraokeState.Loading
            val parts = File(directory, model.name.lowercase())
            val stamp = File(parts, "from")
            if (!stamp.exists() || stamp.readText() != model.sha256) {
                parts.deleteRecursively()
                VocalModel.unpack(file, parts)
                stamp.writeText(model.sha256)
            }
            val net = when (model) {
                KaraokeModel.QUALITY -> MdxNet(VocalModel.open(parts))
                KaraokeModel.LIGHT -> SpleeterNet.open(parts)
            }
            if (!coroutineContext.job.isActive) {
                net.close()
                return
            }
            current = SharedVocalNet(net)
            _state.value = KaraokeState.Ready
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            Timber.tag("Karaoke").w(e, "Model download failed")
            _state.value = KaraokeState.DownloadFailed
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Sem placa gráfica compatível, ou sem a biblioteca nativa (x86).
            Timber.tag("Karaoke").w(e, "Model does not run here")
            _state.value = KaraokeState.Unsupported
        }
    }

    private fun download(
        model: KaraokeModel,
        target: File,
        coroutineContext: CoroutineContext,
    ) {
        _state.value = KaraokeState.Downloading(0f)
        directory.mkdirs()
        val part = File(directory, "${model.fileName}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        client.newCall(Request.Builder().url(RELEASE + model.fileName).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.byteStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var received = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        _state.value = KaraokeState.Downloading((received.toFloat() / model.size).coerceAtMost(1f))
                    }
                }
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (hash != model.sha256 || !part.renameTo(target)) {
            part.delete()
            throw IOException("Unexpected model file")
        }
    }

    private companion object {
        const val RELEASE = "https://github.com/Lelonio/Square/releases/download/stems-1/"
    }
}
