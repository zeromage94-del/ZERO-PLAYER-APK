/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import re.muwmix.yuma.app.init.youTubeMaxresFallbackUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Motor HTTP puro para transferências FLAC:
 * - Suporta download paralelo multi-segmento por HTTP Range com checkpoint retomável (`.part.meta`),
 *   reutilizando um [RandomAccessFile] e um buffer de 64 KB por worker;
 * - Propaga erros HTTP terminais (401/403/404/410) sem repetir inutilmente no modo linear;
 * - Retomada linear validada via [LinearResume] + [RangeSegmentValidator];
 * - Respeita `Retry-After` em HTTP 429 e cancela o [okhttp3.Call] imediatamente em cancelamentos;
 * - Sem header `Referer` indevido do YouTube Music em CDNs lossless.
 */
internal class FlacRangeDownloader(
    private val httpClient: OkHttpClient,
    private val dispatcher: CoroutineDispatcher = FlacDownloadDispatcher,
    private val delayFn: suspend (Long) -> Unit = ::delay,
    private val onLimiterReport: suspend (Boolean) -> Unit = {},
    private val onGateTrouble: suspend () -> Unit = {},
    private val onProgress: suspend (done: Long, total: Long, speed: Long) -> Unit = { _, _, _ -> },
    private val isStopped: () -> Boolean = { false },
    private val parallelMinBytes: Long = PARALLEL_MIN_BYTES,
    private val parallelChunkBytes: Long = PARALLEL_CHUNK_BYTES,
) {
    enum class Outcome { OK, RETRY, FAIL }

    data class TransferResult(
        val outcome: Outcome,
        val lastHttpError: Int = 0,
    )

    private class ParallelRangeUnsupported(message: String) : IOException(message)
    private class TerminalHttpException(val code: Int) : IOException("Terminal HTTP $code")

    /**
     * Baixa [streamUrl] para [tmp] com retomada resiliente: tenta segmentos paralelos por Range
     * quando o servidor anuncia `Accept-Ranges: bytes` e o arquivo tem tamanho suficiente,
     * caindo para stream linear retomável quando necessário.
     */
    suspend fun downloadResilient(
        streamUrl: String,
        tmp: File,
        resumeFingerprint: String,
        titleForLog: String = "",
        knownContentLength: Long? = null,
    ): TransferResult {
        val metaFile = ParallelRangeState.metaFileFor(tmp)
        if (!tmp.exists() || tmp.length() == 0L || metaFile.exists()) {
            tryParallelRangeDownload(streamUrl, tmp, resumeFingerprint, titleForLog, knownContentLength)?.let { return it }
            if (metaFile.exists()) ParallelRangeState.deleteTempAndMeta(tmp)
        }
        if (tmp.exists() && LinearResume.resumableTotal(tmp, resumeFingerprint) == null) {
            ParallelRangeState.deleteTempAndMeta(tmp)
        }
        var lastHttpError = 0
        var attempt = 0
        while (true) {
            val existing = if (tmp.exists()) tmp.length() else 0L
            val expectedTotal = if (existing > 0L) LinearResume.resumableTotal(tmp, resumeFingerprint) else null
            if (existing > 0L && expectedTotal == existing) {
                return TransferResult(Outcome.OK, lastHttpError = 0)
            }
            try {
                val request =
                    Request.Builder()
                        .url(streamUrl)
                        .header("User-Agent", DOWNLOAD_USER_AGENT)
                        .apply { if (existing > 0L) header("Range", "bytes=$existing-") }
                        .build()
                var retryAfterHeader: String? = null
                val stepResult: TransferResult? =
                    httpClient.executeCancellable(request) { response ->
                        val code = response.code
                        lastHttpError = if (response.isSuccessful) 0 else code
                        if (code in TERMINAL_HTTP_STATUS) {
                            return@executeCancellable TransferResult(Outcome.FAIL, lastHttpError = code)
                        }
                        if (code in RETRYABLE_STATUS) {
                            retryAfterHeader = response.header("Retry-After")
                            onLimiterReport(false)
                            onGateTrouble()
                            if (++attempt > MAX_INTERNAL_RETRIES) {
                                return@executeCancellable TransferResult(Outcome.RETRY, lastHttpError = code)
                            }
                            return@executeCancellable null
                        }
                        val append: Boolean
                        val total: Long
                        when (code) {
                            HttpURLConnection.HTTP_PARTIAL -> {
                                val contentRange = response.header("Content-Range")
                                if (existing > 0L && !RangeSegmentValidator.continuesPartial(contentRange, existing, expectedTotal)) {
                                    Timber.tag(LOG_TAG).w("Retomada recusada (%s, tinha %d bytes)", contentRange, existing)
                                    ParallelRangeState.deleteTempAndMeta(tmp)
                                    if (++attempt > MAX_INTERNAL_RETRIES) {
                                        return@executeCancellable TransferResult(Outcome.RETRY, lastHttpError = code)
                                    }
                                    return@executeCancellable null
                                }
                                append = true
                                total = parseTotal(contentRange, response.body.contentLength(), existing)
                            }
                            HttpURLConnection.HTTP_OK -> {
                                append = false
                                total = response.body.contentLength()
                                ParallelRangeState.deleteTempAndMeta(tmp)
                            }
                            416 -> {
                                ParallelRangeState.deleteTempAndMeta(tmp)
                                if (++attempt > MAX_INTERNAL_RETRIES) {
                                    return@executeCancellable TransferResult(Outcome.RETRY, lastHttpError = code)
                                }
                                return@executeCancellable null
                            }
                            else -> return@executeCancellable TransferResult(Outcome.FAIL, lastHttpError = code)
                        }
                        if (!append) LinearResume.save(tmp, resumeFingerprint, total)
                        val body = response.body
                        FileOutputStream(tmp, append).use { out ->
                            body.byteStream().use { input ->
                                copyWithProgress(input, out, existing.takeIf { append } ?: 0L, total)
                            }
                        }
                        val got = tmp.length()
                        if (total > 0L && got < total) {
                            if (++attempt > MAX_INTERNAL_RETRIES) {
                                return@executeCancellable TransferResult(Outcome.RETRY, lastHttpError = 0)
                            }
                            return@executeCancellable null
                        }
                        onLimiterReport(true)
                        TransferResult(Outcome.OK, lastHttpError = 0)
                    }
                if (stepResult != null) return stepResult
                delayFn(backoffDelayMs(attempt, retryAfterHeader))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (e.isStorageFull()) throw e
                lastHttpError = 0
                if (++attempt > MAX_INTERNAL_RETRIES) return TransferResult(Outcome.RETRY, lastHttpError = 0)
                delayFn(backoffDelayMs(attempt))
            }
        }
    }

    internal suspend fun tryParallelRangeDownload(
        streamUrl: String,
        tmp: File,
        resumeFingerprint: String,
        titleForLog: String = "",
        knownContentLength: Long? = null,
    ): TransferResult? {
        val metaFile = ParallelRangeState.metaFileFor(tmp)
        val totalBytes: Long =
            if (knownContentLength != null && knownContentLength > 0L) {
                if (knownContentLength >= parallelMinBytes) knownContentLength else -1L
            } else {
                val headReq =
                    Request.Builder()
                        .url(streamUrl)
                        .head()
                        .header("User-Agent", DOWNLOAD_USER_AGENT)
                        .build()
                try {
                    httpClient.executeCancellable(headReq) { resp ->
                        // Um link assinado só para GET responde 403 ao HEAD e entrega o arquivo normalmente: quem decide é o
                        // GET do modo linear. Desistir aqui fazia falhar o download de uma música que estava tocando.
                        if (resp.code == HttpURLConnection.HTTP_FORBIDDEN) return@executeCancellable -1L
                        if (resp.code in TERMINAL_HTTP_STATUS) {
                            throw TerminalHttpException(resp.code)
                        }
                        if (resp.code in RETRYABLE_STATUS) throw IOException("HEAD HTTP ${resp.code}")
                        if (!resp.isSuccessful) return@executeCancellable -1L
                        val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                        val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        if (acceptRanges.contains("bytes", ignoreCase = true) && len >= parallelMinBytes) len else -1L
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TerminalHttpException) {
                    ParallelRangeState.deleteTempAndMeta(tmp)
                    return TransferResult(Outcome.FAIL, lastHttpError = e.code)
                } catch (e: IOException) {
                    if (metaFile.exists() && tmp.exists()) {
                        Timber.tag(LOG_TAG).i("HEAD falhou (%s); parcial preservado", e.message.orEmpty())
                        onLimiterReport(false)
                        return TransferResult(Outcome.RETRY, lastHttpError = 0)
                    }
                    -1L
                }
            }
        if (totalBytes < parallelMinBytes) {
            if (metaFile.exists()) ParallelRangeState.deleteTempAndMeta(tmp)
            return null
        }

        val workers = parallelSegmentsFor(totalBytes, parallelMinBytes)
        val segments = parallelChunksFor(totalBytes, parallelMinBytes, parallelChunkBytes)
        val resumedState =
            ParallelRangeState.loadValid(
                metaFile = metaFile,
                tmpFile = tmp,
                expectedFingerprint = resumeFingerprint,
                expectedTotalBytes = totalBytes,
                expectedSegmentCount = segments,
            )
        val writtenCounters = AtomicLongArray(segments)
        val initialDone: Long =
            if (resumedState != null) {
                for (idx in 0 until segments) writtenCounters.set(idx, resumedState.written[idx])
                resumedState.totalWritten().also { done ->
                    Timber.tag(LOG_TAG).i(
                        "Retomando Range paralelo (%d/%d bytes, %d blocos) para '%s'",
                        done,
                        totalBytes,
                        segments,
                        titleForLog,
                    )
                }
            } else {
                0L
            }

        val checkpointLock = Any()
        val lastCheckpointNs = AtomicLong(System.nanoTime())
        fun persistCheckpoint() {
            synchronized(checkpointLock) {
                val snapshot = LongArray(segments) { idx -> writtenCounters.get(idx) }
                ParallelRangeState(
                    fingerprint = resumeFingerprint,
                    totalBytes = totalBytes,
                    segmentCount = segments,
                    written = snapshot,
                ).save(metaFile)
            }
        }

        val downloaded = AtomicLong(initialDone)
        val readThisRun = AtomicLong(0L)
        return try {
            if (resumedState == null) {
                persistCheckpoint()
                RandomAccessFile(tmp, "rw").use { raf -> raf.setLength(totalBytes) }
            }
            val lastUiNs = AtomicLong(0L)
            val lastSpeedNs = AtomicLong(System.nanoTime())
            val lastSpeedBytes = AtomicLong(initialDone)
            val nextChunk = AtomicInteger(0)

            coroutineScope {
                suspend fun downloadChunk(
                    idx: Int,
                    raf: RandomAccessFile,
                    buf: ByteArray,
                ) {
                    val rangeStart = ParallelRangeState.segmentStart(idx, totalBytes, segments)
                    if (rangeStart >= totalBytes) return
                    val rangeEnd = ParallelRangeState.segmentEnd(idx, totalBytes, segments)
                    val segmentTotal = ParallelRangeState.segmentTotal(idx, totalBytes, segments)
                    var segAttempt = 0
                    var segWritten = writtenCounters.get(idx)
                    while (segWritten < segmentTotal) {
                        currentCoroutineContext().ensureActive()
                        var retryAfterHeader: String? = null
                        try {
                            val req =
                                Request.Builder()
                                    .url(streamUrl)
                                    .header("User-Agent", DOWNLOAD_USER_AGENT)
                                    .header("Range", "bytes=${rangeStart + segWritten}-$rangeEnd")
                                    .build()
                            httpClient.executeCancellable(req) { resp ->
                                if (resp.code in TERMINAL_HTTP_STATUS) {
                                    throw TerminalHttpException(resp.code)
                                }
                                if (!RangeSegmentValidator.isValidPartialSegment(
                                        code = resp.code,
                                        contentRange = resp.header("Content-Range"),
                                        expectedStart = rangeStart + segWritten,
                                        expectedEnd = rangeEnd,
                                        expectedTotal = totalBytes,
                                    )
                                ) {
                                    if (resp.code in RETRYABLE_STATUS) {
                                        retryAfterHeader = resp.header("Retry-After")
                                        throw IOException("Segment HTTP ${resp.code}")
                                    }
                                    throw ParallelRangeUnsupported(
                                        "segment $idx HTTP ${resp.code} range=${resp.header("Content-Range")}",
                                    )
                                }
                                raf.seek(rangeStart + segWritten)
                                resp.body.byteStream().use { input ->
                                    while (segWritten < segmentTotal) {
                                        currentCoroutineContext().ensureActive()
                                        val maxRead = minOf(buf.size.toLong(), segmentTotal - segWritten).toInt()
                                        val n = input.read(buf, 0, maxRead)
                                        if (n < 0) break
                                        raf.write(buf, 0, n)
                                        segWritten += n
                                        writtenCounters.set(idx, segWritten)
                                        val doneTotal = downloaded.addAndGet(n.toLong())
                                        readThisRun.addAndGet(n.toLong())
                                        val now = System.nanoTime()
                                        val prevCp = lastCheckpointNs.get()
                                        if (now - prevCp >= PARALLEL_CHECKPOINT_INTERVAL_NS &&
                                            lastCheckpointNs.compareAndSet(prevCp, now)
                                        ) {
                                            persistCheckpoint()
                                        }
                                        val prevUi = lastUiNs.get()
                                        if (now - prevUi >= 400_000_000L && lastUiNs.compareAndSet(prevUi, now)) {
                                            val prevSpNs = lastSpeedNs.getAndSet(now)
                                            val prevSpBytes = lastSpeedBytes.getAndSet(doneTotal)
                                            val dt = (now - prevSpNs).coerceAtLeast(1L)
                                            val speed = ((doneTotal - prevSpBytes).coerceAtLeast(0L)) * 1_000_000_000L / dt
                                            onProgress(doneTotal, totalBytes, speed)
                                        }
                                    }
                                }
                                if (segWritten < segmentTotal) throw IOException("Truncated segment $idx")
                                persistCheckpoint()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: TerminalHttpException) {
                            throw e
                        } catch (e: ParallelRangeUnsupported) {
                            throw e
                        } catch (e: IOException) {
                            persistCheckpoint()
                            if (++segAttempt > 2) throw e
                            delayFn(backoffDelayMs(segAttempt, retryAfterHeader))
                        }
                    }
                }

                val jobs =
                    (0 until minOf(workers, segments)).map {
                        async(dispatcher) {
                            val buf = ByteArray(PARALLEL_READ_BUFFER_BYTES)
                            RandomAccessFile(tmp, "rw").use { raf ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val idx = nextChunk.getAndIncrement()
                                    if (idx >= segments) break
                                    downloadChunk(idx, raf, buf)
                                }
                            }
                        }
                    }
                jobs.forEach { it.await() }
            }

            val allComplete =
                (0 until segments).all { idx ->
                    writtenCounters.get(idx) >= ParallelRangeState.segmentTotal(idx, totalBytes, segments)
                }
            if (tmp.length() == totalBytes && allComplete) {
                runCatching { metaFile.delete() }
                onLimiterReport(true)
                TransferResult(Outcome.OK, lastHttpError = 0)
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
                null
            }
        } catch (e: CancellationException) {
            if (isStopped() && downloaded.get() > 0L) {
                persistCheckpoint()
            } else {
                ParallelRangeState.deleteTempAndMeta(tmp)
            }
            throw e
        } catch (e: TerminalHttpException) {
            ParallelRangeState.deleteTempAndMeta(tmp)
            TransferResult(Outcome.FAIL, lastHttpError = e.code)
        } catch (e: ParallelRangeUnsupported) {
            Timber.tag(LOG_TAG).d("Range paralelo não suportado: %s", e.message)
            ParallelRangeState.deleteTempAndMeta(tmp)
            null
        } catch (e: IOException) {
            if (e.isStorageFull()) throw e
            val savedSoFar = downloaded.get()
            if (resumedState != null && readThisRun.get() < RESUME_MIN_PROGRESS_BYTES) {
                Timber.tag(LOG_TAG).i(
                    "Range paralelo retomado sem progresso (%s); baixando em conexão única",
                    e.message.orEmpty(),
                )
                ParallelRangeState.deleteTempAndMeta(tmp)
                null
            } else if (savedSoFar > 0L) {
                persistCheckpoint()
                Timber.tag(LOG_TAG).i(
                    "Range paralelo pausado com %d/%d bytes salvos (%s); retomará por segmento",
                    savedSoFar,
                    totalBytes,
                    e.message.orEmpty(),
                )
                TransferResult(Outcome.RETRY, lastHttpError = 0)
            } else {
                Timber.tag(LOG_TAG).d("Range paralelo abortado sem bytes: %s", e.message)
                ParallelRangeState.deleteTempAndMeta(tmp)
                null
            }
        } catch (e: Exception) {
            Timber.tag(LOG_TAG).d("Range paralelo abortado: %s", e.message)
            ParallelRangeState.deleteTempAndMeta(tmp)
            null
        }
    }

    suspend fun fetchCoverFromCandidates(
        urls: List<String?>,
        coverCache: LruCache<String, ByteArray>? = null,
    ): ByteArray? {
        for (candidate in urls.asSequence().mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }.distinct()) {
            fetchCover(candidate, coverCache)?.let { return it }
        }
        return null
    }

    suspend fun fetchCover(
        url: String?,
        coverCache: LruCache<String, ByteArray>? = null,
    ): ByteArray? {
        if (url.isNullOrBlank() || !url.startsWith("http")) return null
        val big = normalizeCoverUrl(url)
        coverCache?.get(big)?.let { return it }
        val candidates = listOfNotNull(big, youTubeMaxresFallbackUrl(big)).distinct()
        for (candidate in candidates) {
            val fetched =
                try {
                    val req =
                        Request.Builder()
                            .url(candidate)
                            .header("User-Agent", DOWNLOAD_USER_AGENT)
                            .build()
                    httpClient.executeCancellable(req) { resp ->
                        if (!resp.isSuccessful) return@executeCancellable null
                        val body = resp.body
                        val contentLen = body.contentLength()
                        if (contentLen > MAX_COVER_BYTES) return@executeCancellable null
                        val raw = readBoundedBytes(body.byteStream(), MAX_COVER_BYTES) ?: return@executeCancellable null
                        if (raw.isEmpty()) return@executeCancellable null
                        val normalized = normalizeCoverBytes(raw) ?: return@executeCancellable null
                        normalized.takeIf { it.size in 1..MAX_COVER_BYTES && FlacMetadataWriter.imageMime(it) != null }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            if (fetched != null) {
                coverCache?.put(big, fetched)
                return fetched
            }
        }
        return null
    }

    private fun readBoundedBytes(
        input: InputStream,
        maxBytes: Int,
    ): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        input.use { stream ->
            while (true) {
                val read = stream.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    internal fun normalizeCoverUrl(url: String): String =
        when {
            COVER_WH_PARAM_REGEX.containsMatchIn(url) -> url.replace(COVER_WH_PARAM_REGEX, "=w1200-h1200")
            COVER_S_PARAM_REGEX.containsMatchIn(url) -> url.replace(COVER_S_PARAM_REGEX, "=s1200")
            else -> url
        }

    private fun normalizeCoverBytes(raw: ByteArray): ByteArray? {
        if (FlacMetadataWriter.imageMime(raw) != null) return raw
        if (!isWebpBytes(raw)) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return@runCatching null
            var sampleSize = 1
            while (maxDim / sampleSize > MAX_COVER_DIMENSION_PX) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts) ?: return@runCatching null
            try {
                ByteArrayOutputStream().use { out ->
                    if (bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) out.toByteArray() else null
                }
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    private fun isWebpBytes(data: ByteArray): Boolean =
        data.size >= 12 &&
            data[0] == 'R'.code.toByte() &&
            data[1] == 'I'.code.toByte() &&
            data[2] == 'F'.code.toByte() &&
            data[3] == 'F'.code.toByte() &&
            data[8] == 'W'.code.toByte() &&
            data[9] == 'E'.code.toByte() &&
            data[10] == 'B'.code.toByte() &&
            data[11] == 'P'.code.toByte()

    private suspend fun copyWithProgress(
        input: InputStream,
        out: OutputStream,
        start: Long,
        total: Long,
    ) {
        val buf = ByteArray(LINEAR_READ_BUFFER_BYTES)
        var done = start
        var lastUiAt = 0L
        var lastBytes = start
        var lastSpeedAt = System.nanoTime()
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            val now = System.nanoTime()
            if (now - lastUiAt >= 500_000_000L) {
                val dt = (now - lastSpeedAt).coerceAtLeast(1L)
                val speed = (done - lastBytes) * 1_000_000_000L / dt
                lastBytes = done
                lastSpeedAt = now
                lastUiAt = now
                onProgress(done, total, speed)
            }
        }
    }

    private fun parseTotal(contentRange: String?, contentLength: Long, existing: Long): Long {
        val fromRange = contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
        if (fromRange != null && fromRange > 0L) return fromRange
        return if (contentLength > 0L) existing + contentLength else -1L
    }

    companion object {
        private const val LOG_TAG = "FlacDownloadWorker"
        private const val MAX_COVER_BYTES = 8 * 1024 * 1024
        private const val MAX_COVER_DIMENSION_PX = 2048
        private val COVER_WH_PARAM_REGEX = Regex("=w\\d+-h\\d+[^/]*$")
        private val COVER_S_PARAM_REGEX = Regex("=s\\d+[^/]*$")
        const val MAX_INTERNAL_RETRIES = 4
        const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        val RETRYABLE_STATUS = setOf(408, 425, 429, 500, 502, 503, 504)
        val TERMINAL_HTTP_STATUS = setOf(401, 403, 404, 410)

        const val PARALLEL_READ_BUFFER_BYTES = 64 * 1024
        private const val LINEAR_READ_BUFFER_BYTES = 128 * 1024
        const val PARALLEL_MIN_BYTES = 2L * 1024L * 1024L
        const val PARALLEL_HIRES_MIN_BYTES = 15L * 1024L * 1024L
        const val PARALLEL_CHUNK_BYTES = 8L * 1024L * 1024L
        private const val PARALLEL_CHECKPOINT_INTERVAL_NS = 1_500_000_000L
        private const val RESUME_MIN_PROGRESS_BYTES = 256L * 1024L

        fun parallelChunksFor(
            totalBytes: Long,
            minBytes: Long = PARALLEL_MIN_BYTES,
            chunkBytes: Long = PARALLEL_CHUNK_BYTES,
        ): Int {
            val byChunk = ((totalBytes + chunkBytes - 1L) / chunkBytes).coerceAtMost(4096L).toInt()
            return maxOf(parallelSegmentsFor(totalBytes, minBytes), byChunk)
        }

        fun parallelSegmentsFor(
            totalBytes: Long,
            minBytes: Long = PARALLEL_MIN_BYTES,
        ): Int =
            when {
                totalBytes >= PARALLEL_HIRES_MIN_BYTES -> 2
                minBytes < PARALLEL_MIN_BYTES && totalBytes >= minBytes -> 2
                else -> 1
            }

        fun backoffDelayMs(attempt: Int, retryAfterHeader: String? = null): Long {
            val retryAfterMs = parseRetryAfterMs(retryAfterHeader)
            if (retryAfterMs != null) return retryAfterMs
            val base = (400L shl (attempt - 1).coerceAtLeast(0)).coerceAtMost(8_000L)
            return base + (0..250).random()
        }
    }
}

internal fun shouldEmitForegroundUpdate(
    nowNs: Long,
    lastWorkerAtNs: Long,
    lastGlobalAtNs: Long,
    perWorkerIntervalNs: Long = 2_000_000_000L,
    globalIntervalNs: Long = 1_200_000_000L,
): Boolean {
    val workerElapsed = if (lastWorkerAtNs == Long.MIN_VALUE) perWorkerIntervalNs else nowNs - lastWorkerAtNs
    val globalElapsed = if (lastGlobalAtNs == Long.MIN_VALUE) globalIntervalNs else nowNs - lastGlobalAtNs
    return workerElapsed >= perWorkerIntervalNs && globalElapsed >= globalIntervalNs
}

/** Interpreta o cabeçalho HTTP `Retry-After` (segundos inteiros) limitado a [maxMs] para não travar o worker. */
internal fun parseRetryAfterMs(header: String?, maxMs: Long = 30_000L): Long? {
    val seconds = header?.trim()?.toLongOrNull() ?: return null
    if (seconds <= 0L) return null
    return (seconds * 1_000L).coerceAtMost(maxMs)
}

/**
 * Executa uma chamada OkHttp conectada ao [Job] da coroutine atual: qualquer cancelamento
 * (cancelar fila, perda de Wi-Fi, parada do WorkManager) chama `call.cancel()` imediatamente,
 * abortando o socket sem esperar `readTimeout` (30 s).
 */
internal suspend inline fun <T> OkHttpClient.executeCancellable(
    request: Request,
    crossinline block: suspend (okhttp3.Response) -> T,
): T {
    val call = newCall(request)
    val handle =
        currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }
    return try {
        currentCoroutineContext().ensureActive()
        call.execute().use { response ->
            currentCoroutineContext().ensureActive()
            block(response)
        }
    } catch (e: IOException) {
        if (call.isCanceled() && !currentCoroutineContext().isActive) {
            throw CancellationException("HTTP call cancelled", e)
        }
        throw e
    } finally {
        handle?.dispose()
    }
}
