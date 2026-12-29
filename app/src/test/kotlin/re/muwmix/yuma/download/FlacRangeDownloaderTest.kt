/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Testes JVM reais com OkHttp + servidor HTTP loopback local cobrindo o motor [FlacRangeDownloader]:
 * - HTTP 429 com Retry-After;
 * - HTTP 502/503 com backoff;
 * - HTTP 401 no HEAD é terminal; 403 no HEAD deixa o GET decidir (link assinado só para GET);
 * - Download Range paralelo com 1 chunk falhando (recuperação + fallback 200 -> linear);
 * - Retomada de `.part` (linear e paralelo `.part.meta`) após interrupção;
 * - Cancelamento imediato do socket OkHttp ao cancelar a coroutine;
 * - Ausência de `Referer: https://music.youtube.com/` em todas as requisições FLAC.
 */
class FlacRangeDownloaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        client =
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()
    }

    @After
    fun tearDown() {
        server.stop(0)
        client.dispatcher.executorService.shutdownNow()
        client.connectionPool.evictAll()
    }

    @Test
    fun http429HonorsRetryAfterHeaderAndSucceeds() = runBlocking {
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        val getCount = AtomicInteger(0)
        val delays = CopyOnWriteArrayList<Long>()
        val gateTroubleCount = AtomicInteger(0)

        server.createContext("/track") { ex ->
            when (ex.requestMethod) {
                "HEAD" -> {
                    ex.sendResponseHeaders(405, -1)
                    ex.close()
                }
                else -> {
                    if (getCount.getAndIncrement() == 0) {
                        ex.responseHeaders.add("Retry-After", "4")
                        ex.sendResponseHeaders(429, -1)
                        ex.close()
                    } else {
                        ex.sendResponseHeaders(200, payload.size.toLong())
                        ex.responseBody.use { it.write(payload) }
                    }
                }
            }
        }

        val tmp = File(tempFolder.root, "retry429.part")
        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = { ms -> delays += ms },
                onGateTrouble = { gateTroubleCount.incrementAndGet() },
            )
        val result = downloader.downloadResilient("$baseUrl/track", tmp, "fp-429")

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertEquals(0, result.lastHttpError)
        assertEquals(listOf(4_000L), delays)
        assertEquals(1, gateTroubleCount.get())
        assertArrayEquals(payload, tmp.readBytes())
    }

    @Test
    fun http502And503RetryWithExponentialBackoffAndSucceed() = runBlocking {
        val payload = ByteArray(64 * 1024) { ((it * 7) % 256).toByte() }
        val attempts = AtomicInteger(0)
        val delays = CopyOnWriteArrayList<Long>()

        server.createContext("/flaky") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(405, -1)
                ex.close()
                return@createContext
            }
            when (attempts.getAndIncrement()) {
                0 -> {
                    ex.sendResponseHeaders(502, -1)
                    ex.close()
                }
                1 -> {
                    ex.sendResponseHeaders(503, -1)
                    ex.close()
                }
                else -> {
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.use { it.write(payload) }
                }
            }
        }

        val tmp = File(tempFolder.root, "flaky.part")
        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = { ms -> delays += ms },
            )
        val result = downloader.downloadResilient("$baseUrl/flaky", tmp, "fp-flaky")

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertEquals(2, delays.size)
        assertTrue("Expected first backoff >= 400ms, got ${delays[0]}", delays[0] >= 400L)
        assertTrue("Expected second backoff >= 800ms, got ${delays[1]}", delays[1] >= 800L)
        assertArrayEquals(payload, tmp.readBytes())
    }

    @Test
    fun http401InHeadFailsImmediatelyAnd403AsksTheGetOnce() = runBlocking {
        for ((status, expectedGets) in listOf(401 to 0, 403 to 1)) {
            val headCount = AtomicInteger(0)
            val getCount = AtomicInteger(0)
            val path = "/terminal-$status"
            server.createContext(path) { ex ->
                if (ex.requestMethod == "HEAD") headCount.incrementAndGet() else getCount.incrementAndGet()
                ex.sendResponseHeaders(status, -1)
                ex.close()
            }

            val tmp = File(tempFolder.root, "term_$status.part")
            val downloader =
                FlacRangeDownloader(
                    httpClient = client,
                    dispatcher = Dispatchers.IO,
                    delayFn = {},
                )
            val result = downloader.downloadResilient("$baseUrl$path", tmp, "fp-$status")

            assertEquals(FlacRangeDownloader.Outcome.FAIL, result.outcome)
            assertEquals(status, result.lastHttpError)
            assertEquals(1, headCount.get())
            assertEquals("GET requests after HEAD $status", expectedGets, getCount.get())
            assertFalse(tmp.exists())
        }
    }

    @Test
    fun linkThatRefusesHeadButServesGetIsDownloaded() = runBlocking {
        val payload = ByteArray(64 * 1024) { ((it * 5 + 1) % 256).toByte() }
        server.createContext("/get-only") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(403, -1)
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.write(payload)
            }
            ex.close()
        }

        val tmp = File(tempFolder.root, "get-only.part")
        val downloader = FlacRangeDownloader(httpClient = client, dispatcher = Dispatchers.IO, delayFn = {})
        val result = downloader.downloadResilient("$baseUrl/get-only", tmp, "fp-get-only")

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertArrayEquals(payload, tmp.readBytes())
    }

    @Test
    fun http403InParallelChunkFailsImmediatelyWithoutLinearFallback() = runBlocking {
        val total = 512 * 1024
        val getCount = AtomicInteger(0)

        server.createContext("/chunk403") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.responseHeaders.add("Content-Length", total.toString())
                ex.sendResponseHeaders(200, -1)
                ex.close()
                return@createContext
            }
            getCount.incrementAndGet()
            ex.sendResponseHeaders(403, -1)
            ex.close()
        }

        val tmp = File(tempFolder.root, "chunk403.part")
        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = {},
                parallelMinBytes = 256 * 1024L,
                parallelChunkBytes = 256 * 1024L,
            )
        val result = downloader.downloadResilient("$baseUrl/chunk403", tmp, "fp-chunk403")

        assertEquals(FlacRangeDownloader.Outcome.FAIL, result.outcome)
        assertEquals(403, result.lastHttpError)
        // Sem fallback linear adicional após 403 nos chunks paralelos (no máximo 2 workers em voo).
        assertTrue("Expected at most 2 parallel chunk requests, got ${getCount.get()}", getCount.get() <= 2)
    }

    @Test
    fun parallelRangeRecoversFromSingleChunkTransientFailureAndReassemblesExactBytes() = runBlocking {
        val total = 600 * 1024
        val payload = ByteArray(total) { ((it * 13 + 5) % 256).toByte() }
        val chunk1FailedOnce = AtomicBoolean(false)
        val seenReferers = CopyOnWriteArrayList<String?>()

        server.createContext("/parallel") { ex ->
            seenReferers += ex.requestHeaders.getFirst("Referer")
            if (ex.requestMethod == "HEAD") {
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.responseHeaders.add("Content-Length", total.toString())
                ex.sendResponseHeaders(200, -1)
                ex.close()
                return@createContext
            }
            val range = ex.requestHeaders.getFirst("Range").orEmpty()
            val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(range)!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toInt()
            if (start > 0 && chunk1FailedOnce.compareAndSet(false, true)) {
                ex.sendResponseHeaders(503, -1)
                ex.close()
                return@createContext
            }
            val len = end - start + 1
            ex.responseHeaders.add("Content-Range", "bytes $start-$end/$total")
            ex.sendResponseHeaders(206, len.toLong())
            ex.responseBody.use { it.write(payload, start, len) }
        }

        val tmp = File(tempFolder.root, "parallel.part")
        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = {},
                parallelMinBytes = 256 * 1024L,
                parallelChunkBytes = 200 * 1024L,
            )
        val result = downloader.downloadResilient("$baseUrl/parallel", tmp, "fp-parallel")

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertTrue(chunk1FailedOnce.get())
        assertArrayEquals(payload, tmp.readBytes())
        assertFalse(ParallelRangeState.metaFileFor(tmp).exists())
        assertTrue("No Referer header must be sent on FLAC requests", seenReferers.all { it == null })
    }

    @Test
    fun linearPartResumeContinuesFromExistingBytesAfterInterruption() = runBlocking {
        val total = 160 * 1024
        val payload = ByteArray(total) { ((it * 3 + 11) % 256).toByte() }
        val rangeHeaders = CopyOnWriteArrayList<String?>()
        val seenReferers = CopyOnWriteArrayList<String?>()

        server.createContext("/resume") { ex ->
            seenReferers += ex.requestHeaders.getFirst("Referer")
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(405, -1)
                ex.close()
                return@createContext
            }
            val range = ex.requestHeaders.getFirst("Range")
            rangeHeaders += range
            val start =
                range?.let { Regex("bytes=(\\d+)-").matchEntire(it)?.groupValues?.get(1)?.toInt() }
                    ?: 0
            val len = total - start
            if (start > 0) {
                ex.responseHeaders.add("Content-Range", "bytes $start-${total - 1}/$total")
                ex.sendResponseHeaders(206, len.toLong())
            } else {
                ex.sendResponseHeaders(200, total.toLong())
            }
            ex.responseBody.use { it.write(payload, start, len) }
        }

        val tmp = File(tempFolder.root, "resume.part")
        val prefixLen = 60 * 1024
        tmp.writeBytes(payload.copyOfRange(0, prefixLen))
        LinearResume.save(tmp, "fp-resume", total.toLong())

        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = {},
            )
        val result = downloader.downloadResilient("$baseUrl/resume", tmp, "fp-resume")

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertEquals(listOf("bytes=$prefixLen-"), rangeHeaders)
        assertArrayEquals(payload, tmp.readBytes())
        assertTrue("No Referer header must be sent on linear resume", seenReferers.all { it == null })
    }

    @Test
    fun parallelPartMetaCheckpointResumesOnlyUnfinishedChunks() = runBlocking {
        val total = 400 * 1024
        val payload = ByteArray(total) { ((it * 19 + 1) % 256).toByte() }
        val requestedStarts = CopyOnWriteArrayList<Int>()

        server.createContext("/par-resume") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.responseHeaders.add("Content-Length", total.toString())
                ex.sendResponseHeaders(200, -1)
                ex.close()
                return@createContext
            }
            val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(ex.requestHeaders.getFirst("Range").orEmpty())!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toInt()
            requestedStarts += start
            val len = end - start + 1
            ex.responseHeaders.add("Content-Range", "bytes $start-$end/$total")
            ex.sendResponseHeaders(206, len.toLong())
            ex.responseBody.use { it.write(payload, start, len) }
        }

        val tmp = File(tempFolder.root, "par_resume.part")
        val chunk0Size = ParallelRangeState.segmentTotal(0, total.toLong(), 2).toInt()
        java.io.RandomAccessFile(tmp, "rw").use { raf ->
            raf.setLength(total.toLong())
            raf.write(payload, 0, chunk0Size)
        }
        ParallelRangeState(
            fingerprint = "fp-par-resume",
            totalBytes = total.toLong(),
            segmentCount = 2,
            written = longArrayOf(chunk0Size.toLong(), 0L),
        ).save(ParallelRangeState.metaFileFor(tmp))

        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = {},
                parallelMinBytes = 200 * 1024L,
                parallelChunkBytes = 200 * 1024L,
            )
        val result = downloader.downloadResilient("$baseUrl/par-resume", tmp, "fp-par-resume")

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertEquals(listOf(chunk0Size), requestedStarts)
        assertArrayEquals(payload, tmp.readBytes())
    }

    @Test
    fun cancellingCoroutineAbortsInFlightHttpCallImmediately() = runBlocking {
        val streamStarted = CountDownLatch(1)

        server.createContext("/stalled") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(405, -1)
                ex.close()
                return@createContext
            }
            ex.sendResponseHeaders(200, 10_000_000L)
            ex.responseBody.write(ByteArray(4096) { 0x42 })
            ex.responseBody.flush()
            streamStarted.countDown()
            try {
                // Segura o socket aberto muito além do tempo do teste para provar cancelamento imediato.
                Thread.sleep(20_000L)
            } catch (_: InterruptedException) {
            } finally {
                runCatching { ex.close() }
            }
        }

        val tmp = File(tempFolder.root, "stalled.part")
        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = {},
            )

        val job =
            async(Dispatchers.IO) {
                downloader.downloadResilient("$baseUrl/stalled", tmp, "fp-stalled")
            }

        assertTrue("Stream should start promptly", streamStarted.await(3, TimeUnit.SECONDS))
        val cancelStartMs = System.currentTimeMillis()
        job.cancel()
        var caught: Throwable? = null
        try {
            job.await()
        } catch (t: Throwable) {
            caught = t
        }
        val elapsedMs = System.currentTimeMillis() - cancelStartMs

        assertTrue("Expected CancellationException, got $caught", caught is CancellationException)
        assertTrue("Expected immediate cancel (< 2000ms), took ${elapsedMs}ms", elapsedMs < 2_000L)
        assertNull(parseRetryAfterMs("invalid"))
        assertEquals(12_000L, parseRetryAfterMs("12"))
        assertEquals(30_000L, parseRetryAfterMs("120", maxMs = 30_000L))
    }

    @Test
    fun fetchCoverFromCandidatesFallsBackWhenFirstUrlFails() = runBlocking {
        val validJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(32)
        server.createContext("/cover-404.jpg") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/cover-ok.jpg") { ex ->
            ex.sendResponseHeaders(200, validJpeg.size.toLong())
            ex.responseBody.use { it.write(validJpeg) }
        }
        val downloader = FlacRangeDownloader(httpClient = client, dispatcher = Dispatchers.IO, delayFn = {})

        val bytes = downloader.fetchCoverFromCandidates(listOf("$baseUrl/cover-404.jpg", "$baseUrl/cover-ok.jpg"))

        assertArrayEquals(validJpeg, bytes)
        assertEquals("https://lh3.googleusercontent.com/abc=w1200-h1200", downloader.normalizeCoverUrl("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"))
        assertEquals("https://yt3.ggpht.com/xyz=s1200", downloader.normalizeCoverUrl("https://yt3.ggpht.com/xyz=s192-c-k-c0x00ffffff-no-rj"))
    }

    @Test
    fun partFileNameForSongIdIsDeterministicAndSafe() {
        assertEquals(".fJ9rUzIMcZQ.part", FlacDownloadWorker.partFileNameFor("fJ9rUzIMcZQ"))
        val spotifyPart = FlacDownloadWorker.partFileNameFor("spotify:3n3Ppam7vgaVa1iaRUc9Lp")
        assertEquals(spotifyPart, FlacDownloadWorker.partFileNameFor("spotify:3n3Ppam7vgaVa1iaRUc9Lp"))
        assertFalse(spotifyPart.contains(':'))
        assertTrue(spotifyPart.startsWith(".") && spotifyPart.endsWith(".part"))
    }

    @Test
    fun knownContentLengthSkipsHeadRequestInParallelRangeDownload() = runBlocking {
        val total = 512 * 1024
        val payload = ByteArray(total) { ((it * 11 + 3) % 256).toByte() }
        val headCount = AtomicInteger(0)

        server.createContext("/skip-head") { ex ->
            if (ex.requestMethod == "HEAD") {
                headCount.incrementAndGet()
                ex.sendResponseHeaders(405, -1)
                ex.close()
                return@createContext
            }
            val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(ex.requestHeaders.getFirst("Range").orEmpty())!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toInt()
            val len = end - start + 1
            ex.responseHeaders.add("Content-Range", "bytes $start-$end/$total")
            ex.sendResponseHeaders(206, len.toLong())
            ex.responseBody.use { it.write(payload, start, len) }
        }

        val tmp = File(tempFolder.root, "skip_head.part")
        val downloader =
            FlacRangeDownloader(
                httpClient = client,
                dispatcher = Dispatchers.IO,
                delayFn = {},
                parallelMinBytes = 256 * 1024L,
                parallelChunkBytes = 256 * 1024L,
            )
        val result =
            downloader.downloadResilient(
                streamUrl = "$baseUrl/skip-head",
                tmp = tmp,
                resumeFingerprint = "fp-skip-head",
                knownContentLength = total.toLong(),
            )

        assertEquals(FlacRangeDownloader.Outcome.OK, result.outcome)
        assertEquals("HEAD should be skipped when knownContentLength is provided", 0, headCount.get())
        assertArrayEquals(payload, tmp.readBytes())
    }
}
