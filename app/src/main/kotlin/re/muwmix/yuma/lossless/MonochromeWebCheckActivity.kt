/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lossless

import android.annotation.SuppressLint
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.json.JSONObject
import re.muwmix.yuma.R

/**
 * Abre `https://monochrome.st/challenge` diretamente num WebView visível (sem iframe e sem
 * spoofing de origem), exatamente como o YumaPlayer upstream, lendo o campo padrão
 * `cf-turnstile-response` assim que a verificação conclui.
 */
class MonochromeWebCheckActivity : ComponentActivity() {

    internal data class Request(
        val url: String,
        val tokenField: String,
        val deferred: CompletableDeferred<String?>,
        val started: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var loadingIndicator: ProgressBar? = null
    private var request: Request? = null
    private var startedAtMs = 0L
    private var finished = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (finished) return
            val currentRequest = request ?: return
            val view = webView ?: return
            view.evaluateJavascript(readScript(currentRequest.tokenField)) { result ->
                if (finished) return@evaluateJavascript
                val reading = runCatching { JSONArray(result) }.getOrNull()
                val found = reading?.optString(0).orEmpty()
                if (found.isNotEmpty()) {
                    complete(found)
                    return@evaluateJavascript
                }
                // Fica com o indicador de carregamento até o widget precisar de toque do usuário
                val needsTap = (reading?.optInt(1) ?: 0) > ShownHeightPx
                view.visibility = if (needsTap) View.VISIBLE else View.INVISIBLE
                loadingIndicator?.visibility = if (needsTap) View.GONE else View.VISIBLE
                if (SystemClock.elapsedRealtime() - startedAtMs > TimeoutMs) {
                    complete(null)
                } else {
                    mainHandler.postDelayed(this, PollMs)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val currentRequest = currentRequest() ?: run {
            finish()
            return
        }
        request = currentRequest
        activeActivity = this
        currentRequest.started.complete(Unit)
        startedAtMs = SystemClock.elapsedRealtime()
        configureSystemBars()

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val cardPadding = dp(CardPaddingDp)
        val maxCardWidth = dp(MaxCardWidthDp)
        val availableWidth = resources.displayMetrics.widthPixels - dp(CardHorizontalMarginDp * 2)
        val cardWidth = minOf(availableWidth, maxCardWidth).coerceAtLeast(1)
        val innerWidth = (cardWidth - cardPadding * 2).coerceAtLeast(1)
        val widgetWidth = minOf(dp(WidgetWidthDp), innerWidth)
        val widgetHeight = dp(WidgetHeightDp)

        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setBackgroundColor(Color.TRANSPARENT)
            val webView = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webView, true)
            }
            visibility = View.INVISIBLE
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val nextUrl = request.url?.toString()
                    if (!re.muwmix.yuma.utils.AppSecurityPolicies.isSafeHttpsWebViewUrl(nextUrl)) {
                        return true
                    }
                    return request.isForMainFrame
                }

                // Sem isto, a queda do renderizador do WebView fecha o app inteiro (e a música).
                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail,
                ): Boolean {
                    complete(null)
                    return true
                }
            }
            layoutParams = FrameLayout.LayoutParams(widgetWidth, widgetHeight, Gravity.CENTER)
        }
        webView = view

        val spinner = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(TitleColor)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }
        loadingIndicator = spinner

        val titleView = TextView(this).apply {
            text = getString(R.string.monochrome_session_dialog_title)
            setTextColor(TitleColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply {
                marginEnd = dp(12)
            }
        }

        val cancelButton = TextView(this).apply {
            text = getString(android.R.string.cancel)
            setTextColor(TitleColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(CancelBgColor)
                cornerRadius = dp(12).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { complete(null) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(titleView)
            addView(cancelButton)
        }

        val subtitleView = TextView(this).apply {
            text = getString(R.string.monochrome_session_dialog_desc)
            setTextColor(SubtitleColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(16)
            }
        }

        val contentFrame = FrameLayout(this).apply {
            minimumHeight = dp(ContentMinHeightDp)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(spinner)
            addView(view)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(cardPadding, cardPadding, cardPadding, cardPadding)
            background = GradientDrawable().apply {
                setColor(CardSurfaceColor)
                cornerRadius = dp(CardCornerRadiusDp).toFloat()
                setStroke(dp(1).coerceAtLeast(1), CardBorderColor)
            }
            elevation = dp(12).toFloat()
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                cardWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
            addView(headerRow)
            addView(subtitleView)
            addView(contentFrame)
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(BackdropColor)
            setOnClickListener { complete(null) }
            addView(card)
        })
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    complete(null)
                }
            },
        )
        view.loadUrl(currentRequest.url)
        mainHandler.postDelayed(pollRunnable, PollMs)
    }

    @Suppress("DEPRECATION")
    private fun configureSystemBars() {
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = BackdropColor
        window.navigationBarColor = BackdropColor
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(pollRunnable)
        if (activeActivity === this) activeActivity = null
        if (!finished && isFinishing) {
            finished = true
            val pending = request
            clearIf(pending)
            pending?.deferred?.complete(null)
        }
        loadingIndicator = null
        webView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun complete(token: String?) {
        if (finished) return
        finished = true
        mainHandler.removeCallbacks(pollRunnable)
        val pending = request
        clearIf(pending)
        pending?.deferred?.complete(token)
        finish()
    }

    private fun readScript(field: String): String {
        val name = JSONObject.quote(field)
        return "(function(){var f=document.getElementsByName($name)[0];return [f?f.value:'',document.body?document.body.scrollHeight:0];})()"
    }

    companion object {
        private const val TimeoutMs = 90_000L
        private const val PollMs = 400L
        private const val ShownHeightPx = 8
        private const val WidgetWidthDp = 300
        private const val WidgetHeightDp = 65
        private const val MaxCardWidthDp = 360
        private const val CardHorizontalMarginDp = 24
        private const val CardPaddingDp = 20
        private const val CardCornerRadiusDp = 24
        private const val ContentMinHeightDp = 72
        private const val BackdropColor = 0xFF0E0E12.toInt()
        private const val CardSurfaceColor = 0xFF1C1C22.toInt()
        private const val CardBorderColor = 0x26FFFFFF
        private const val TitleColor = 0xFFF5F5F7.toInt()
        private const val SubtitleColor = 0xB3FFFFFF.toInt()
        private const val CancelBgColor = 0x1AFFFFFF

        private var pending: Request? = null

        @Volatile
        private var activeActivity: MonochromeWebCheckActivity? = null

        internal fun begin(request: Request) {
            synchronized(this) {
                pending?.deferred?.complete(null)
                pending = request
            }
        }

        internal fun abandon(deferred: CompletableDeferred<String?>) {
            synchronized(this) {
                if (pending?.deferred === deferred) pending = null
            }
            deferred.complete(null)
        }

        internal fun finishActive() {
            val activity = activeActivity ?: return
            activity.runOnUiThread { activity.finish() }
        }

        private fun currentRequest(): Request? = synchronized(this) { pending }

        private fun clearIf(request: Request?) {
            synchronized(this) {
                if (pending === request) pending = null
            }
        }
    }
}
