/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.innertube.browse

import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import re.muwmix.yuma.innertube.models.YouTubeClient
import re.muwmix.yuma.innertube.models.YouTubeLocale
import re.muwmix.yuma.innertube.models.body.BrowseBody
import re.muwmix.yuma.innertube.models.body.GetQueueBody
import re.muwmix.yuma.innertube.models.body.GetSearchSuggestionsBody
import re.muwmix.yuma.innertube.models.body.GetTranscriptBody
import re.muwmix.yuma.innertube.models.body.NextBody
import re.muwmix.yuma.innertube.models.body.SearchBody
import re.muwmix.yuma.innertube.network.InnerTubeHttp
import re.muwmix.yuma.innertube.network.PlaybackAuthState
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
internal class InnerTubeBrowse(private val http: InnerTubeHttp) {
    suspend fun search(
        client: YouTubeClient,
        query: String? = null,
        params: String? = null,
        continuation: String? = null,
        useAccountContext: Boolean = true,
        authState: PlaybackAuthState,
        locale: YouTubeLocale,
        useLoginForBrowse: Boolean,
    ): HttpResponse = http.withRetry {
        val sendLogin = useAccountContext && useLoginForBrowse
        val authenticated = sendLogin && client.loginSupported && authState.hasLoginCookie
        http.clientFor(authenticated).post("search") {
            with(http) {
                ytClient(
                    client = client,
                    setLogin = sendLogin,
                    authState = authState,
                    includeVisitorData = useAccountContext,
                )
            }
            setBody(
                SearchBody(
                    context =
                        client.toContext(
                            locale,
                            if (useAccountContext) authState.visitorData else null,
                            if (useAccountContext && useLoginForBrowse) authState.accountDataSyncId else null,
                        ),
                    query = query,
                    params = params,
                ),
            )
            parameter("continuation", continuation)
            parameter("ctoken", continuation)
        }
    }

    suspend fun browse(
        client: YouTubeClient,
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        setLogin: Boolean = false,
        authState: PlaybackAuthState,
        locale: YouTubeLocale,
        useLoginForBrowse: Boolean,
    ): HttpResponse = http.withRetry {
        val sendLogin = setLogin || useLoginForBrowse
        val authenticated = sendLogin && client.loginSupported && authState.hasLoginCookie
        http.clientFor(authenticated).post("browse") {
            with(http) {
                ytClient(
                    client = client,
                    setLogin = sendLogin,
                    authState = authState,
                )
            }
            setBody(
                BrowseBody(
                    context =
                        client.toContext(
                            locale,
                            authState.visitorData,
                            if (setLogin || useLoginForBrowse) authState.accountDataSyncId else null,
                        ),
                    browseId = browseId,
                    params = params,
                    continuation = continuation,
                ),
            )
        }
    }

    suspend fun next(
        client: YouTubeClient,
        videoId: String?,
        playlistId: String?,
        playlistSetVideoId: String?,
        index: Int?,
        params: String?,
        continuation: String? = null,
        authState: PlaybackAuthState,
        queueLocale: YouTubeLocale,
    ): HttpResponse = http.withRetry {
        http.client.post(client.requestApiUrl("next")) {
            with(http) {
                ytClient(client, setLogin = true, authState = authState)
            }
            setBody(
                NextBody(
                    context = client.toContext(queueLocale, authState.visitorData, authState.accountDataSyncId),
                    videoId = videoId,
                    playlistId = playlistId,
                    playlistSetVideoId = playlistSetVideoId,
                    index = index,
                    params = params,
                    continuation = continuation,
                ),
            )
        }
    }

    suspend fun getSearchSuggestions(
        client: YouTubeClient,
        input: String,
        authState: PlaybackAuthState,
        locale: YouTubeLocale,
    ): HttpResponse = http.withRetry {
        http.clientFor(authenticated = false).post("music/get_search_suggestions") {
            with(http) {
                ytClient(client, authState = authState)
            }
            setBody(
                GetSearchSuggestionsBody(
                    context = client.toContext(locale, authState.visitorData, null),
                    input = input,
                ),
            )
        }
    }

    suspend fun getQueue(
        client: YouTubeClient,
        videoIds: List<String>?,
        playlistId: String?,
        authState: PlaybackAuthState,
        locale: YouTubeLocale,
    ): HttpResponse = http.withRetry {
        http.clientFor(authenticated = false).post("music/get_queue") {
            with(http) {
                ytClient(client, authState = authState)
            }
            setBody(
                GetQueueBody(
                    context = client.toContext(locale, authState.visitorData, null),
                    videoIds = videoIds,
                    playlistId = playlistId,
                ),
            )
        }
    }

    suspend fun getTranscript(
        client: YouTubeClient,
        videoId: String,
        authState: PlaybackAuthState,
        locale: YouTubeLocale,
    ): HttpResponse = http.withRetry {
        http.clientFor(authenticated = false).post("https://music.youtube.com/youtubei/v1/get_transcript") {
            parameter("key", "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX3")
            headers {
                append("Content-Type", "application/json")
            }
            setBody(
                GetTranscriptBody(
                    context = client.toContext(locale, null, null),
                    params =
                        Base64.Default.encode(
                            "\n${11.toChar()}$videoId".encodeToByteArray(),
                        ),
                ),
            )
        }
    }

    suspend fun getSwJsData(): HttpResponse = http.withRetry {
        http.clientFor(authenticated = false).get("https://music.youtube.com/sw.js_data")
    }
}
