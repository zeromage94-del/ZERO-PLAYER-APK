/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.innertube.live

import kotlinx.coroutines.runBlocking
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YouTubeClient
import re.muwmix.yuma.innertube.models.YouTubeLocale
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Searches and plays real songs on YouTube. Runs only with ZP_SERVICE_CHECK=true. */
class YouTubeServiceCheck {
    @Before
    fun onlyWhenAsked() = assumeTrue(System.getenv("ZP_SERVICE_CHECK") == "true")

    @Test
    fun songsAreFoundAndTheirAudioDownloads() {
        // The app always sends a country; a machine without one gets HTTP 400 from the search.
        YouTube.locale = YouTubeLocale(gl = "BR", hl = "pt-BR")
        val problems = SONGS.mapNotNull { song -> problemWith(song)?.let { "$song: $it" } }
        println("YouTube check: ${SONGS.size - problems.size} of ${SONGS.size} songs OK")
        problems.forEach(::println)

        // GitHub's addresses are often asked to sign in. That says nothing about the app.
        val blocked = problems.count { BLOCKED in it }
        assumeTrue("YouTube asked this machine to sign in, so only the search was checked", blocked < SONGS.size)
        assertTrue(problems.joinToString("\n"), problems.size - blocked <= ALLOWED_FAILURES)
    }

    @Test
    fun fallbackClientsDeliverPlayableAudio() =
        runBlocking {
            YouTube.locale = YouTubeLocale(gl = "BR", hl = "pt-BR")
            if (YouTube.visitorData == null) YouTube.visitorData = YouTube.visitorData().getOrNull()
            val clients = listOf(YouTubeClient.ANDROID_VR_NO_AUTH, YouTubeClient.MOBILE, YouTubeClient.IOS)
            val outcomes =
                clients.map { client ->
                    val label = "${client.clientName}@${client.clientVersion}"
                    val player =
                        YouTube
                            .player(videoId = "fJ9rUzIMcZQ", client = client)
                            .getOrElse { return@map FallbackClientResult.Failure("$label: ${describe(it)}") }
                    val status = player.playabilityStatus
                    if (status.status != "OK") {
                        val message = "$label: ${status.status} ${status.reason.orEmpty()}".trim()
                        return@map if (isDatacenterSignInBlock(status.status, status.reason)) {
                            FallbackClientResult.SignInBlocked(message)
                        } else {
                            FallbackClientResult.Failure(message)
                        }
                    }
                    val url =
                        player.streamingData
                            ?.adaptiveFormats
                            ?.filter { it.isAudio && !it.url.isNullOrBlank() }
                            ?.maxByOrNull { it.bitrate }
                            ?.url ?: return@map FallbackClientResult.Failure("$label: no direct audio URL")
                    val req =
                        Request
                            .Builder()
                            .url(url)
                            .header("User-Agent", client.userAgent)
                            .header("Range", "bytes=0-1023")
                            .build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            FallbackClientResult.Failure("$label: audio HTTP ${resp.code}")
                        } else {
                            println("$label: OK (HTTP ${resp.code})")
                            FallbackClientResult.Ok(label)
                        }
                    }
                }

            val evaluation = evaluateFallbackClients(outcomes)
            evaluation.blockedMessages.forEach { println("Sign-in gated on CI IP: $it") }
            evaluation.failureMessages.forEach(::println)
            assertTrue(evaluation.failureMessages.joinToString("\n"), evaluation.failureMessages.isEmpty())
            assumeTrue(
                "YouTube asked this machine to sign in for all fallback clients",
                !evaluation.allSignInBlocked,
            )
        }

    private fun problemWith(song: String): String? =
        runBlocking {
            if (YouTube.visitorData == null) YouTube.visitorData = YouTube.visitorData().getOrNull()
            val started = System.nanoTime()
            val found =
                YouTube
                    .search(query = song, filter = YouTube.SearchFilter.FILTER_SONG, useAccountContext = false)
                    .getOrElse { return@runBlocking "search failed: ${describe(it)}" }
                    .items
                    .filterIsInstance<SongItem>()
                    .firstOrNull() ?: return@runBlocking "search found no song"
            val searched = System.nanoTime()
            val player =
                YouTube
                    .player(videoId = found.id, client = YouTubeClient.VISIONOS)
                    .getOrElse { return@runBlocking "player failed: ${describe(it)}" }
            val status = player.playabilityStatus
            if (status.status != "OK") {
                val blocked = isDatacenterSignInBlock(status.status, status.reason)
                return@runBlocking "${if (blocked) BLOCKED else "player said"} ${status.status}: ${status.reason}"
            }
            val url =
                player.streamingData
                    ?.adaptiveFormats
                    ?.filter { it.isAudio }
                    ?.maxByOrNull { it.bitrate }
                    ?.url ?: return@runBlocking "no audio URL in the answer"
            val resolved = System.nanoTime()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", YouTubeClient.VISIONOS.userAgent)
                    .header("Range", "bytes=0-65535")
                    .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runBlocking "audio answered HTTP ${response.code}"
                if (response.body.bytes().isEmpty()) return@runBlocking "audio came empty"
            }
            println(
                "$song: search ${ms(started, searched)} ms, player ${ms(searched, resolved)} ms, " +
                    "audio ${ms(resolved, System.nanoTime())} ms",
            )
            null
        }

    private fun ms(
        from: Long,
        to: Long,
    ) = (to - from) / 1_000_000

    private fun describe(error: Throwable) = "${error.javaClass.simpleName} ${error.message.orEmpty().take(300)}"

    internal sealed interface FallbackClientResult {
        data class Ok(val label: String) : FallbackClientResult

        data class SignInBlocked(val message: String) : FallbackClientResult

        data class Failure(val message: String) : FallbackClientResult
    }

    internal data class FallbackEvaluation(
        val failureMessages: List<String>,
        val blockedMessages: List<String>,
        val allSignInBlocked: Boolean,
    )

    internal companion object {
        const val BLOCKED = "search OK, sign-in wanted to play:"
        val NOT_A_BOT = Regex("""\bbot\b""", RegexOption.IGNORE_CASE)
        const val ALLOWED_FAILURES = 1
        val http = OkHttpClient()

        fun isDatacenterSignInBlock(
            status: String,
            reason: String?,
        ): Boolean = status == "LOGIN_REQUIRED" || NOT_A_BOT.containsMatchIn(reason.orEmpty())

        fun evaluateFallbackClients(results: List<FallbackClientResult>): FallbackEvaluation {
            val failures = results.filterIsInstance<FallbackClientResult.Failure>().map { it.message }
            val blocked = results.filterIsInstance<FallbackClientResult.SignInBlocked>().map { it.message }
            return FallbackEvaluation(
                failureMessages = failures,
                blockedMessages = blocked,
                allSignInBlocked = results.isNotEmpty() && blocked.size == results.size,
            )
        }

        val SONGS =
            listOf(
                "The Killers Mr. Brightside",
                "Queen Bohemian Rhapsody",
                "Michael Jackson Billie Jean",
                "Legião Urbana Tempo Perdido",
                "Duran Duran Ordinary World",
            )
    }
}
