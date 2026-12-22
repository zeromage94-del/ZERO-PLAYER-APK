package re.muwmix.yuma.playback

import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import re.muwmix.yuma.innertube.network.SharedHttpClient
import re.muwmix.yuma.lyrics.model.LyricsEntry
import timber.log.Timber
import kotlin.math.abs
import kotlin.math.roundToInt

/** A curva "mais repetido" do YouTube: quanto cada trecho de [segmentMs] é repetido, de 0 a 1. */
data class Heatmap(
    val segmentMs: Long,
    val intensity: List<Float>,
) {
    val durationMs: Long get() = segmentMs * intensity.size
}

/**
 * Onde começa a melhor parte da música: o pico da curva "mais repetido" ou, sem ela, o primeiro refrão da letra
 * sincronizada. Sem nenhum dos dois não há resposta, em vez de um ponto qualquer.
 *
 * Adaptado do Echo Music (GPL-3.0), https://github.com/EchoMusicApp/Echo-Music
 */
object BestPart {
    private const val SKIP_HEAD_MS = 5_000L
    private const val SKIP_TAIL_MS = 30_000L
    private const val MIN_SONG_MS = 60_000L

    /** O FLAC pode ser outra edição: com tempos diferentes a curva do vídeo aponta para o lugar errado. */
    private const val MAX_LENGTH_DIFFERENCE_MS = 8_000L

    private const val MIN_MARKERS = 10
    private const val MIN_RISE = 0.08f
    private const val MIN_LIFT = 0.03f
    private const val SMOOTH_HALF_MS = 4_500.0
    private const val TREND_HALF_MS = 45_000.0
    private const val TREND_FLOOR = 0.05f

    fun startMs(
        heat: Heatmap?,
        lines: List<LyricsEntry>,
        durationMs: Long,
    ): Long? {
        val timed = lines.filter { it.time > 0 && it.text.isNotBlank() }
        val fits = heat?.takeIf { durationMs <= 0 || abs(it.durationMs - durationMs) <= MAX_LENGTH_DIFFERENCE_MS }
        val target = fits?.let { peakMs(it) } ?: chorusMs(timed, durationMs) ?: return null
        return snap(target, timed.map { it.time })
    }

    internal fun peakMs(heat: Heatmap): Long? {
        val duration = heat.durationMs
        val n = heat.intensity.size
        if (duration < MIN_SONG_MS || n < MIN_MARKERS) return null
        val seg = heat.segmentMs

        val half = (SMOOTH_HALF_MS / seg).roundToInt().coerceAtLeast(1)
        val smooth =
            FloatArray(n) { i ->
                heat.intensity.subList((i - half).coerceAtLeast(0), (i + half).coerceAtMost(n - 1) + 1).average().toFloat()
            }
        // Quase toda curva cai do começo ao fim: conta o quanto sobe acima da vizinhança, não a altura.
        val wide = (TREND_HALF_MS / seg).roundToInt().coerceAtLeast(3)
        val trend =
            FloatArray(n) { i ->
                val window = ((i - wide).coerceAtLeast(1)..(i + wide).coerceAtMost(n - 1)).map { smooth[it] }.sorted()
                window[window.size / 2]
            }

        fun rise(values: (Int) -> Float, i: Int) = values(i) / trend[i].coerceAtLeast(TREND_FLOOR) - 1f

        val head = maxOf(SKIP_HEAD_MS, 2 * seg)
        val candidates = (0 until n).filter { it * seg >= head && it * seg <= duration - SKIP_TAIL_MS }
        val peak = candidates.maxByOrNull { rise(smooth::get, it) } ?: return null
        if (rise(smooth::get, peak) < MIN_RISE || smooth[peak] - trend[peak] < MIN_LIFT) return null

        // Volta do topo até onde a subida começa.
        val floor = rise(smooth::get, peak) * 0.5f
        var start = peak
        while (start - 1 >= candidates.first() && rise(smooth::get, start - 1) >= floor) start--
        val jump = (start..peak).firstOrNull { rise(heat.intensity::get, it) >= floor } ?: start
        return jump * seg
    }

    internal fun chorusMs(
        timed: List<LyricsEntry>,
        durationMs: Long,
    ): Long? {
        if (durationMs in 1 until MIN_SONG_MS || timed.size < 4) return null
        val keys = timed.map { line -> line.text.lowercase().filter { it.isLetterOrDigit() } }
        val counts = keys.filter { it.length >= 4 }.groupingBy { it }.eachCount()
        val most = counts.values.maxOrNull()?.takeIf { it >= 2 } ?: return null
        val limit = if (durationMs > 0) durationMs - SKIP_TAIL_MS else Long.MAX_VALUE
        val first = keys.indices.firstOrNull { counts[keys[it]] == most && timed[it].time in SKIP_HEAD_MS..limit } ?: return null
        var start = first
        while (start > 0 && first - start < 4 && timed[start - 1].time >= SKIP_HEAD_MS) {
            val count = counts[keys[start - 1]] ?: 0
            if (count < 2 || count < most - 1) break
            start--
        }
        return timed[start].time
    }

    /** Começa no início do verso mais perto, e não no meio de uma palavra. */
    internal fun snap(
        targetMs: Long,
        lineStarts: List<Long>,
    ): Long {
        val line =
            lineStarts
                .filter { it in (targetMs - 4_000)..(targetMs + 1_500) }
                .minByOrNull { abs(it - targetMs) + if (it > targetMs) 1_500 else 0 }
        return (if (line != null) line - 250 else targetMs - 1_000).coerceAtLeast(0)
    }

    internal fun parseHeatmap(answer: JSONObject): Heatmap? {
        val list = findMarkers(answer) ?: return null
        val markers =
            (0 until list.length())
                .mapNotNull { list.optJSONObject(it) }
                .mapNotNull { marker ->
                    val start = marker.optLong("startMillis", -1).takeIf { it >= 0 } ?: return@mapNotNull null
                    val length = marker.optLong("durationMillis", 0).takeIf { it > 0 } ?: return@mapNotNull null
                    val heat = marker.optDouble("intensityScoreNormalized").takeIf { !it.isNaN() } ?: return@mapNotNull null
                    Triple(start, length, heat.toFloat().coerceIn(0f, 1f))
                }.sortedBy { it.first }
        if (markers.size < MIN_MARKERS) return null
        return Heatmap(markers.map { it.second }.sorted()[markers.size / 2], markers.map { it.third })
    }

    private fun findMarkers(node: Any?): JSONArray? =
        when (node) {
            is JSONObject ->
                node
                    .optJSONObject("macroMarkersListEntity")
                    ?.optJSONObject("markersList")
                    ?.takeIf { it.optString("markerType") == "MARKER_TYPE_HEATMAP" }
                    ?.optJSONArray("markers")
                    ?: node.keys().asSequence().firstNotNullOfOrNull { findMarkers(node.opt(it)) }
            is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { findMarkers(node.opt(it)) }
            else -> null
        }
}

/** Busca a curva no YouTube só quando o usuário pede (perto de 50 KB) e guarda as últimas em memória. */
object HeatmapSource {
    private const val TIMEOUT_MS = 8_000L
    private const val CLIENT_VERSION = "2.20250101.00.00"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val kept = LruCache<String, Heatmap>(50)

    suspend fun load(videoId: String): Heatmap? {
        if (!VIDEO_ID.matches(videoId)) return null
        kept[videoId]?.let { return it }
        return try {
            withTimeoutOrNull(TIMEOUT_MS) { runInterruptible(Dispatchers.IO) { request(videoId) } }?.also { kept.put(videoId, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "No heatmap for %s", videoId)
            null
        }
    }

    private fun request(videoId: String): Heatmap? {
        val client = JSONObject().put("clientName", "WEB").put("clientVersion", CLIENT_VERSION).put("hl", "en").put("gl", "US")
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("videoId", videoId)
        val request =
            Request
                .Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .header("Origin", "https://www.youtube.com")
                .post(body.toString().toRequestBody(JSON_TYPE))
                .build()
        return SharedHttpClient.baseClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) BestPart.parseHeatmap(JSONObject(response.body.string())) else null
        }
    }
}
