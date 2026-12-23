package re.muwmix.yuma.playback.audio

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Um fone medido pelo projeto AutoEq. */
data class AutoEqEntry(
    val name: String,
    val source: String,
    /** Pasta do fone em `results/`, já codificada para URL. */
    val path: String,
)

/**
 * Busca de curvas do AutoEq (MIT, https://github.com/jaakkopasanen/AutoEq) pelo nome do fone.
 *
 * O índice é um arquivo só, guardado no aparelho; cada curva é baixada quando escolhida.
 * Ideia da busca on-line vinda do MuSicX (GPL-3.0, https://github.com/ufoptg/MuSicX).
 */
@Singleton
class AutoEqCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val lock = Mutex()
    private val indexFile get() = File(context.filesDir, "autoeq_index.md")

    @Volatile
    private var entries: List<AutoEqEntry>? = null

    /** Lança [IOException] só quando não há índice novo nem guardado. */
    suspend fun entries(): List<AutoEqEntry> =
        entries ?: lock.withLock {
            entries ?: withContext(Dispatchers.IO) {
                val remote = runCatching { parseIndex(loadIndex()) }.getOrDefault(emptyList())
                val merged = BUILTIN_ENTRIES + remote
                if (merged.isEmpty()) throw IOException("AutoEq index is empty")
                merged
            }.also { entries = it }
        }

    suspend fun load(entry: AutoEqEntry): AutoEqProfile? =
        withContext(Dispatchers.IO) {
            if (entry.path.startsWith(BUILTIN_PATH_PREFIX)) {
                val id = entry.path.removePrefix(BUILTIN_PATH_PREFIX)
                val builtIn = re.muwmix.yuma.car.CarAudioProfiles.byId(id) ?: return@withContext null
                return@withContext AutoEqProfile(
                    id = "builtin_${builtIn.id}",
                    name = builtIn.displayName,
                    category = if (builtIn.category == re.muwmix.yuma.car.AudioProfileCategory.CAR) "Carro" else "Bluetooth / Fones",
                    preampDb = builtIn.preampDb,
                    bandGainsDb = builtIn.gainsDb,
                )
            }
            AutoEqParser.parseParametricText(download(fixedBandUrl(entry)), profileName = entry.name)
        }

    private fun loadIndex(): String {
        val cached = indexFile.takeIf { it.exists() }
        if (cached != null && System.currentTimeMillis() - cached.lastModified() < INDEX_TTL_MS) return cached.readText()
        return try {
            download("$BASE_URL/INDEX.md").also { text ->
                if (parseIndex(text).isNotEmpty()) indexFile.writeText(text)
            }
        } catch (e: IOException) {
            Timber.tag("AutoEq").w(e, "Index not refreshed")
            cached?.readText() ?: throw e
        }
    }

    private fun download(url: String): String =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("AutoEq answered ${response.code}")
            response.body.string()
        }

    companion object {
        private const val BASE_URL = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
        private const val INDEX_TTL_MS = 30L * 24 * 60 * 60 * 1000
        private const val MAX_RESULTS = 60
        private const val BUILTIN_PATH_PREFIX = "__builtin__/"

        /** Perfis calibrados embutidos no app (funcionam offline e cobrem lançamentos recentes como Huawei FreeClip 2). */
        private val BUILTIN_ENTRIES: List<AutoEqEntry> =
            re.muwmix.yuma.car.CarAudioProfiles.All.map { profile ->
                AutoEqEntry(
                    name = profile.displayName,
                    source = "Zero Player Calibrado",
                    path = "$BUILTIN_PATH_PREFIX${profile.id}",
                )
            }

        private val IndexLine = Regex("""^- \[(.+)]\(\./(.+)\) by (.+)$""")

        /** Quem mede com mais cuidado aparece primeiro, a mesma ordem recomendada pelo AutoEq. */
        private val PreferredSources = listOf("oratory1990", "crinacle", "Rtings")

        internal fun parseIndex(text: String): List<AutoEqEntry> =
            text.lineSequence().mapNotNull { line ->
                val (name, path, source) = IndexLine.find(line.trimEnd())?.destructured ?: return@mapNotNull null
                AutoEqEntry(name = name, source = source, path = path)
            }.toList()

        /** O EQ do app tem as mesmas dez bandas (31 Hz a 16 kHz, Q 1,41) do FixedBandEQ: os ganhos entram sem aproximação. */
        internal fun fixedBandUrl(entry: AutoEqEntry): String =
            "$BASE_URL/${entry.path}/${entry.path.substringAfterLast('/')}%20FixedBandEQ.txt"

        internal fun search(
            entries: List<AutoEqEntry>,
            query: String,
        ): List<AutoEqEntry> {
            val words = query.lowercase().split(Regex("[^\\p{L}\\p{N}+]+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return emptyList()
            val wanted = squash(query)
            return entries
                .filter { entry ->
                    // "wh1000xm5" acha "WH-1000XM5"; as palavras podem vir em qualquer ordem.
                    val name = squash(entry.name)
                    words.all { squash(it) in name }
                }.sortedWith(
                    compareBy(
                        { if (squash(it.name) == wanted) 0 else 1 },
                        { it.name.length },
                        { it.name },
                        { entry -> PreferredSources.indexOfFirst { entry.source.startsWith(it) }.let { if (it < 0) PreferredSources.size else it } },
                    ),
                ).take(MAX_RESULTS)
        }

        private fun squash(text: String) = text.lowercase().filter { it.isLetterOrDigit() || it == '+' }
    }
}
