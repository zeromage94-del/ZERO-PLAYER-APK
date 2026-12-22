/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.login

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.auth.LoginEvent
import re.muwmix.yuma.auth.LoginScreenState
import re.muwmix.yuma.auth.LoginViewModel
import re.muwmix.yuma.ui.component.IconButton
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.AppSecurityPolicies
import re.muwmix.yuma.utils.getCleanChromeUserAgent
import re.muwmix.yuma.utils.keepScrollGestures
import re.muwmix.yuma.utils.resetAuthWebViewSession

const val LOGIN_ROUTE = "login"
const val LOGIN_URL_ARGUMENT = "url"

fun buildLoginRoute(startUrl: String? = null): String {
    val resolvedUrl =
        startUrl
            ?.trim()
            ?.takeIf { AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl(it) }
            ?: return LOGIN_ROUTE
    return "$LOGIN_ROUTE?$LOGIN_URL_ARGUMENT=${Uri.encode(resolvedUrl)}"
}

private const val DEFAULT_LOGIN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"

private val YOUTUBE_COOKIE_URLS =
    listOf(
        "https://music.youtube.com",
        "https://www.youtube.com",
        "https://youtube.com",
    )

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    navController: NavController,
    startUrl: String? = null,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    @Suppress("UNUSED_VARIABLE")
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val loginSuccessMessage = stringResource(R.string.login_success)
    var webView by remember { mutableStateOf<WebView?>(null) }
    val safeStartUrl = remember(startUrl) {
        AppSecurityPolicies.sanitizeGoogleLoginStartUrl(startUrl, DEFAULT_LOGIN_URL)
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }

    LaunchedEffect(viewModel, loginSuccessMessage) {
        viewModel.events.collect { event ->
            when (event) {
                LoginEvent.Completed -> {
                    Toast.makeText(context, loginSuccessMessage, Toast.LENGTH_SHORT).show()
                    navController.navigateUp()
                }
            }
        }
    }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.login)) },
                navigationIcon = {
                    re.muwmix.yuma.ui.component.YumaBackButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { innerPadding ->
        AndroidView(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding(),
                factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(0)
                        keepScrollGestures()
                        val cookieManager = CookieManager.getInstance()
                        var extractionJob: Job? = null
                        val currentTrustedPageUrl = java.util.concurrent.atomic.AtomicReference<String?>(safeStartUrl)

                        fun startSessionExtraction(view: WebView, currentUrl: String?, restart: Boolean = false) {
                            val activeUrl = currentUrl ?: view.url
                            currentTrustedPageUrl.set(activeUrl)
                            val isYouTubePage = AppSecurityPolicies.isTrustedYouTubeOrigin(activeUrl)
                            if (isYouTubePage) {
                                mergeYouTubeCookies(cookieManager, activeUrl)?.let { cookie ->
                                    viewModel.onCookiesCaptured(cookie)
                                }
                            }
                            if (!isYouTubePage) return
                            if (!restart && extractionJob?.isActive == true) return

                            extractionJob?.cancel()
                            extractionJob = coroutineScope.launch {
                                repeat(20) {
                                    val pageUrl = view.url ?: currentUrl
                                    currentTrustedPageUrl.set(pageUrl)
                                    if (!AppSecurityPolicies.isTrustedYouTubeOrigin(pageUrl)) {
                                        return@launch
                                    }
                                    val cookie = mergeYouTubeCookies(cookieManager, pageUrl)
                                    if (cookie != null) {
                                        viewModel.onCookiesCaptured(cookie)
                                    }
                                    view.loadUrl(
                                        "javascript:void((function(){try{var c=window.ytcfg;if(c&&c.get){var v=c.get('VISITOR_DATA');if(v){Android.onRetrieveVisitorData(v);return}}var y=window.yt&&window.yt.config_;if(y&&y.VISITOR_DATA){Android.onRetrieveVisitorData(y.VISITOR_DATA);return}var s=document.querySelectorAll('script');for(var i=0;i<s.length;i++){var m=s[i].textContent.match(/\"VISITOR_DATA\":\"([^\"]+)\"/);if(m){Android.onRetrieveVisitorData(m[1]);return}}}catch(e){}})())",
                                    )
                                    view.loadUrl(
                                        "javascript:void((function(){try{var c=window.ytcfg;if(c&&c.get){var d=c.get('DATASYNC_ID');if(d){Android.onRetrieveDataSyncId(d);return}}var y=window.yt&&window.yt.config_;if(y&&y.DATASYNC_ID){Android.onRetrieveDataSyncId(y.DATASYNC_ID);return}var s=document.querySelectorAll('script');for(var i=0;i<s.length;i++){var m=s[i].textContent.match(/[\\\"'](?:DATASYNC_ID|dataSyncId)[\\\"']\\s*:\\s*[\\\"']([^\\\"']+)[\\\"']/);if(m){Android.onRetrieveDataSyncId(m[1]);return}}}catch(e){}})())",
                                    )
                                    view.loadUrl(
                                        "javascript:void((function(){try{var c=window.ytcfg;if(c&&c.get){var t=c.get('PO_TOKEN');if(t){Android.onRetrievePoToken(t);return}}var s=document.querySelectorAll('script');for(var i=0;i<s.length;i++){var m=s[i].textContent.match(/\"PO_TOKEN\":\"([^\"]+)\"/);if(m){Android.onRetrievePoToken(m[1]);return}}}catch(e){}})())",
                                    )
                                    if (cookie?.contains("SAPISID") == true && viewModel.screenState.value is LoginScreenState.Success) {
                                        return@launch
                                    }
                                    delay(500L)
                                }
                            }
                        }

                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        webViewClient =
                            object : WebViewClient() {
                                // Sem isto, a queda do renderizador do WebView fecha o app inteiro (e a música).
                                override fun onRenderProcessGone(
                                    view: WebView,
                                    detail: android.webkit.RenderProcessGoneDetail,
                                ): Boolean {
                                    extractionJob?.cancel()
                                    navController.navigateUp()
                                    return true
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: android.webkit.WebResourceRequest?,
                                ): Boolean {
                                    val target = request?.url?.toString() ?: return true
                                    if (AppSecurityPolicies.isSafeHttpsWebViewUrl(target)) {
                                        view?.loadUrl(target, mapOf("X-Requested-With" to ""))
                                        return true
                                    }
                                    // Bloqueia esquemas inseguros (http://, file://, content://, javascript:)
                                    return true
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: android.graphics.Bitmap?,
                                ) {
                                    super.onPageStarted(view, url, favicon)
                                    currentTrustedPageUrl.set(url)
                                }

                                override fun onPageFinished(
                                    view: WebView,
                                    url: String?,
                                ) {
                                    startSessionExtraction(view, url, restart = true)
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean,
                                ) {
                                    super.doUpdateVisitedHistory(view, url, isReload)
                                    if (view != null) {
                                        startSessionExtraction(view, url, restart = false)
                                    }
                                }
                            }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            userAgentString = getCleanChromeUserAgent(context)
                        }
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onRetrieveVisitorData(visitorData: String) {
                                    if (!AppSecurityPolicies.isTrustedYouTubeOrigin(currentTrustedPageUrl.get())) return
                                    viewModel.onVisitorDataExtracted(visitorData)
                                }

                                @JavascriptInterface
                                fun onRetrieveDataSyncId(dataSyncId: String) {
                                    if (!AppSecurityPolicies.isTrustedYouTubeOrigin(currentTrustedPageUrl.get())) return
                                    viewModel.onDataSyncIdExtracted(dataSyncId)
                                }

                                @JavascriptInterface
                                fun onRetrievePoToken(poToken: String) {
                                    if (!AppSecurityPolicies.isTrustedYouTubeOrigin(currentTrustedPageUrl.get())) return
                                    viewModel.onPoTokenExtracted(poToken)
                                }
                            },
                            "Android",
                        )
                        loadUrl(safeStartUrl, mapOf("X-Requested-With" to ""))
                        webView = this
                    }
                },
            )
        }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }
}

private fun mergeYouTubeCookies(
    cookieManager: CookieManager,
    currentUrl: String? = null,
): String? {
    val cookieParts = linkedMapOf<String, String>()
    val candidateUrls = linkedSetOf<String>()

    currentUrl.toYouTubeCookieOrigin()?.let(candidateUrls::add)
    candidateUrls.addAll(YOUTUBE_COOKIE_URLS)

    cookieManager.flush()

    candidateUrls.forEach { url ->
        cookieManager
            .getCookie(url)
            ?.split(";")
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.forEach { part ->
                val separatorIndex = part.indexOf('=')
                if (separatorIndex <= 0) return@forEach

                val key = part.substring(0, separatorIndex).trim()
                val value = part.substring(separatorIndex + 1).trim()
                if (key.isNotEmpty()) {
                    cookieParts[key] = value
                }
            }
    }

    return cookieParts
        .takeIf { it.isNotEmpty() }
        ?.entries
        ?.joinToString(separator = "; ") { (key, value) -> "$key=$value" }
}

private fun String?.toYouTubeCookieOrigin(): String? {
    val parsed = this?.let(Uri::parse) ?: return null
    val host = parsed.host?.lowercase() ?: return null
    if (host != "youtube.com" && !host.endsWith(".youtube.com")) return null

    val scheme =
        parsed.scheme
            ?.takeIf { it.equals("https", ignoreCase = true) || it.equals("http", ignoreCase = true) }
            ?: "https"

    return "$scheme://$host"
}
