/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.audiolab.quality

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import re.muwmix.yuma.R
import re.muwmix.yuma.flaccore.community.CommunityLosslessSource
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Abre a verificação oficial do Monochrome (`https://monochrome.st/challenge`) num WebView visível
 * para o próprio usuário concluir o check de sessão e liberar downloads FLAC sem conta por várias horas.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MonochromeSessionDialog(
    onSessionReady: (session: String, expiresSec: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var statusText by remember { mutableStateOf<String?>(null) }
    val exchanging = remember { AtomicBoolean(false) }

    val wrapperHtml = remember {
        """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <style>
            html, body { margin: 0; padding: 0; background: transparent; display: flex; justify-content: center; align-items: center; min-height: 128px; font-family: sans-serif; }
            iframe { border: 0; width: 100%; height: 116px; background: transparent; }
          </style>
        </head>
        <body>
          <iframe src="${CommunityLosslessSource.MONOCHROME_CHALLENGE_URL}" title="Monochrome check"></iframe>
          <script>
            window.addEventListener('message', function(e) {
              if (e.origin !== 'https://monochrome.st') return;
              var d = e.data;
              if (!d || d.type !== 'monochrome-challenge') return;
              if (d.state === 'done' && typeof d.token === 'string' && window.MonochromeBridge) {
                window.MonochromeBridge.onToken(d.token);
              } else if (d.state === 'error' && window.MonochromeBridge) {
                window.MonochromeBridge.onError('challenge error');
              }
            });
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.monochrome_session_dialog_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = statusText ?: stringResource(R.string.monochrome_session_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = CommunityLosslessSource.BROWSER_USER_AGENT
                            val webView = this
                            CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                                setAcceptThirdPartyCookies(webView, true)
                            }
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
                            }
                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onToken(token: String) {
                                        if (!exchanging.compareAndSet(false, true)) return
                                        scope.launch {
                                            statusText = ctx.getString(R.string.monochrome_session_exchanging)
                                            val client = OkHttpClient.Builder()
                                                .connectTimeout(10, TimeUnit.SECONDS)
                                                .readTimeout(15, TimeUnit.SECONDS)
                                                .build()
                                            val res = CommunityLosslessSource.exchangeMonochromeSession(client, token)
                                            if (res != null) {
                                                onSessionReady(res.session, res.expiresSec)
                                            } else {
                                                exchanging.set(false)
                                                statusText = ctx.getString(R.string.monochrome_session_failed)
                                            }
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onError(msg: String) {
                                        scope.launch {
                                            exchanging.set(false)
                                            statusText = ctx.getString(R.string.monochrome_session_failed)
                                        }
                                    }
                                },
                                "MonochromeBridge",
                            )
                            loadDataWithBaseURL("https://monochrome.st/", wrapperHtml, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.removeJavascriptInterface("MonochromeBridge")
                        view.destroy()
                    },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
