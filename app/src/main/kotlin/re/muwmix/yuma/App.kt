/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.os.StrictMode
import androidx.datastore.preferences.core.edit
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import java.util.concurrent.TimeUnit
import re.muwmix.yuma.app.init.createAppImageLoader
import re.muwmix.yuma.app.init.initializeDeferredAsync
import re.muwmix.yuma.cipher.CipherBootstrap
import re.muwmix.yuma.cipher.CipherEngineType
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.*
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.YouTubeLocale
import re.muwmix.yuma.innertube.network.SharedHttpClient
import re.muwmix.yuma.lyrics.language.JapaneseDictionary
import re.muwmix.yuma.lyrics.language.Romanizer
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyGraphqlClient
import re.muwmix.yuma.spotify.SpotifyHashDiscovery
import re.muwmix.yuma.spotify.SpotifyHashRefresher
import re.muwmix.yuma.ui.screens.settings.graphics.DeviceGraphicsClassifier
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.utils.ProxyAuth
import re.muwmix.yuma.utils.SyncUtils
import re.muwmix.yuma.utils.clearPlaybackAuthSession
import re.muwmix.yuma.utils.clearPlaybackWebAuthSession
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.potoken.BotGuardTokenGenerator
import timber.log.Timber
import java.io.File
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@HiltAndroidApp
class App :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {
    @Inject internal lateinit var syncUtils: dagger.Lazy<SyncUtils>
    @Inject lateinit var deviceGraphicsClassifier: DeviceGraphicsClassifier
    @Inject internal lateinit var musicDatabase: dagger.Lazy<re.muwmix.yuma.db.MusicDatabase>
    @Inject internal lateinit var openRouterCredentialStore: dagger.Lazy<re.muwmix.yuma.ai.OpenRouterCredentialStore>

    private val workManagerExecutor by lazy {
        val threadIndex = AtomicInteger(1)
        Executors.newFixedThreadPool(WORK_MANAGER_CONCURRENCY) { runnable ->
            Thread(runnable, "zero-wm-${threadIndex.getAndIncrement()}").apply { isDaemon = true }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setExecutor(workManagerExecutor)
            .setTaskExecutor(workManagerExecutor)
            .setMaxSchedulerLimit(20)
            .build()

    internal val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile internal var isInitialized = false
    internal val didRunImageCacheTrim = AtomicBoolean(false)
    private val imageLoaderInitialized = AtomicBoolean(false)

    private fun currentProcessName(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            val pid = android.os.Process.myPid()
            val activityManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
            activityManager?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }

    @OptIn(DelicateCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        // Silencia o aviso "SLF4J(W): No SLF4J providers were found" emitido pelo Ktor no boot.
        runCatching { System.setProperty("slf4j.internal.verbosity", "ERROR") }
        val t0 = if (BuildConfig.DEBUG) re.muwmix.yuma.playback.PlaybackTiming.markProcessStart() else 0L
        if (BuildConfig.DEBUG) {
            re.muwmix.yuma.innertube.InnerTube.TimingHook.onRetry = { attempt, delayMs ->
                Timber.tag(re.muwmix.yuma.playback.PlaybackTiming.TAG).d(
                    "HTTP_RETRY attempt=$attempt delayMs=$delayMs tNs=${re.muwmix.yuma.playback.PlaybackTiming.nowNanos()}"
                )
            }
        }
        instance = this
        if (currentProcessName()?.endsWith(":crash") == true) {
            if (BuildConfig.DEBUG) {
                Timber.plant(Timber.DebugTree())
            }
            return
        }
        applicationScope.launch(Dispatchers.IO) {
            re.muwmix.yuma.utils.ShaderCacheGuard.clearIfFull(this@App)
        }
        BotGuardTokenGenerator.initialize(this)
        Romanizer.japaneseDictionary =
            JapaneseDictionary.create(this) {
                SharedHttpClient.newBuilder().callTimeout(5, TimeUnit.MINUTES).build()
            }
        PreferenceStore.start(this)
        // Pré-aquece banco, FFmpeg, DSP e SharedPreferences em paralelo fora da Main Thread
        // (sem enfileirar o banco atrás do carregamento de bibliotecas nativas).
        applicationScope.launch(Dispatchers.IO) {
            runCatching { musicDatabase.get() }.onFailure { Timber.w(it, "Early database open failed") }
        }
        applicationScope.launch(Dispatchers.IO) {
            runCatching { re.muwmix.yuma.playback.engine.FfmpegFlac.isUsable() }
            runCatching { re.muwmix.yuma.audiodsp.DjFilterAudioProcessor.preloadNativeLibrary() }
        }
        applicationScope.launch(Dispatchers.IO) {
            runCatching {
                getSharedPreferences("_settings", MODE_PRIVATE).getBoolean("dark_theme", true)
                getSharedPreferences("yuma_prefs", MODE_PRIVATE).getBoolean("is_first_launch", true)
            }
        }
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedSqlLiteObjects()
                    .penaltyLog()
                    .build(),
            )
            Timber.plant(Timber.DebugTree())
            Timber.tag(re.muwmix.yuma.playback.PlaybackTiming.TAG).d("PROCESS_START tNs=$t0")
        }
        try {
            Timber.plant(re.muwmix.yuma.utils.GlobalLogTree())
            // Em Release a telemetria só inicia sob demanda (tela de Debug), evitando OnFrameMetricsAvailableListener
            // em todo frame e leituras periódicas de /proc/pid/smaps (getProcessMemoryInfo) em segundo plano.
            if (BuildConfig.DEBUG) {
                re.muwmix.yuma.utils.PerformanceTelemetry.start(this)
            }
        } catch (_: Exception) {
        }

        // Logs do módulo flaccore (Qobuz/qbdlx) passam a sair pelo Timber do app.
        re.muwmix.yuma.flaccore.FlacLogger.sink =
            re.muwmix.yuma.flaccore.FlacLogger.Sink { level, tag, message ->
                val tree = Timber.tag(tag)
                when {
                    level.intValue() >= java.util.logging.Level.SEVERE.intValue() -> tree.e(message)
                    level.intValue() >= java.util.logging.Level.WARNING.intValue() -> tree.w(message)
                    level.intValue() >= java.util.logging.Level.INFO.intValue() -> tree.i(message)
                    else -> tree.d(message)
                }
            }
        initializeCriticalSync()
        initializeDeferredAsync()
        applicationScope.launch(Dispatchers.IO) {
            installSpotifyHashRefresher()
            // Apaga credenciais de provedores de IA removidos; só uma chave sk-or-* é reaproveitada.
            runCatching { openRouterCredentialStore.get().migrateLegacy() }
                .onFailure { Timber.w(it, "OpenRouter credential migration failed") }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (currentProcessName()?.endsWith(":crash") == true) return
        val memoryCache =
            if (imageLoaderInitialized.get()) {
                SingletonImageLoader.get(this).memoryCache
            } else {
                null
            }
        val action =
            applyTrimMemory(
                level = level,
                maxCacheSize = memoryCache?.maxSize ?: 0L,
                trimCacheToSize = { targetSize -> memoryCache?.trimToSize(targetSize) },
                clearCache = { memoryCache?.clear() },
                clearCoverCache = {
                    re.muwmix.yuma.download.FlacDownloadWorker.clearCoverCache()
                    re.muwmix.yuma.ui.component.BlurEffectCache.clear()
                    re.muwmix.yuma.ui.component.lyrics.clearLyricsBlurEffectCache()
                },
            )
        // O WebView do BotGuard ocupa um processo inteiro; em segundo plano ele só apressa o sistema a matar o app.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            applicationScope.launch { BotGuardTokenGenerator.onAppBackgrounded() }
        }
        if (action != TrimMemoryAction.NONE) {
            Timber.i("onTrimMemory level=%d action=%s", level, action)
        }
    }

    private fun initializeCriticalSync() {
        CipherBootstrap.init(this, CipherEngineType.QUICKJS)
        ProxyAuth.init()

        Spotify.logger = { level, message ->
            when (level) {
                "D" -> Timber.tag("SpotifyPipeline").d(message)
                "W" -> Timber.tag("SpotifyPipeline").w(message)
                "E" -> Timber.tag("SpotifyPipeline").e(message)
                else -> Timber.tag("SpotifyPipeline").i(message)
            }
        }
    }

    private fun installSpotifyHashRefresher() {
        val refresher =
            SpotifyHashRefresher(
                discovery =
                    SpotifyHashDiscovery(
                        fetch = { url -> SpotifyGraphqlClient.gqlClient.get(url) { header(HttpHeaders.Accept, "*/*") }.bodyAsText() },
                    ),
                store = File(filesDir, "spotify_gql_hashes.json"),
            )
        Spotify.hashRefresher = refresher
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        imageLoaderInitialized.set(true)
        return createAppImageLoader(context)
    }

    companion object {
        private const val WORK_MANAGER_CONCURRENCY = 6

        private val accountSessionMutex = Mutex()
        private val fallbackBackgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        lateinit var instance: App
            private set

        internal fun applicationScopeOrNull(): CoroutineScope? =
            if (::instance.isInitialized) instance.applicationScope else null

        internal fun resolveTrimMemoryAction(level: Int): TrimMemoryAction =
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> TrimMemoryAction.CLEAR_ALL
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> TrimMemoryAction.TRIM_HALF
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> TrimMemoryAction.CLEAR_ALL
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> TrimMemoryAction.TRIM_HALF
                else -> TrimMemoryAction.NONE
            }

        internal fun applyTrimMemory(
            level: Int,
            maxCacheSize: Long,
            trimCacheToSize: (Long) -> Unit,
            clearCache: () -> Unit,
            clearCoverCache: () -> Unit,
        ): TrimMemoryAction {
            val action = resolveTrimMemoryAction(level)
            when (action) {
                TrimMemoryAction.CLEAR_ALL -> {
                    clearCache()
                    clearCoverCache()
                }
                TrimMemoryAction.TRIM_HALF -> {
                    if (maxCacheSize > 0L) trimCacheToSize(maxCacheSize / 2)
                    clearCoverCache()
                }
                TrimMemoryAction.NONE -> Unit
            }
            return action
        }

        suspend fun <T> withAccountSessionLock(block: suspend () -> T): T =
            accountSessionMutex.withLock { block() }

        suspend fun forgetAccountSuspend(
            context: Context,
            clearWebAuthSession: Boolean = true,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            webSessionCleaner: (Context) -> Unit = { clearPlaybackWebAuthSession(it) },
            dataStoreCleaner: suspend (Context) -> Unit = { ctx ->
                ctx.dataStore.edit { settings -> settings.clearPlaybackAuthSession() }
            },
        ) {
            withAccountSessionLock {
                withContext(ioDispatcher) {
                    if (clearWebAuthSession) {
                        webSessionCleaner(context)
                    }
                    dataStoreCleaner(context)
                }
            }
        }

        fun forgetAccount(
            context: Context,
            clearWebAuthSession: Boolean = true,
            scope: CoroutineScope = applicationScopeOrNull() ?: fallbackBackgroundScope,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            webSessionCleaner: (Context) -> Unit = { clearPlaybackWebAuthSession(it) },
            dataStoreCleaner: suspend (Context) -> Unit = { ctx ->
                ctx.dataStore.edit { settings -> settings.clearPlaybackAuthSession() }
            },
        ): Job {
            val appContext = context.applicationContext ?: context
            return scope.launch(ioDispatcher) {
                try {
                    forgetAccountSuspend(
                        context = appContext,
                        clearWebAuthSession = clearWebAuthSession,
                        ioDispatcher = ioDispatcher,
                        webSessionCleaner = webSessionCleaner,
                        dataStoreCleaner = dataStoreCleaner,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Timber.e(error, "Failed to forget account session")
                }
            }
        }
    }
}

internal enum class TrimMemoryAction {
    NONE,
    TRIM_HALF,
    CLEAR_ALL,
}
