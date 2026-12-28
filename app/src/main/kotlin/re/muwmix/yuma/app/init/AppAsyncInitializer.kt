/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.app.init

import android.content.Intent
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.App
import re.muwmix.yuma.DebugActivity
import re.muwmix.yuma.constants.*
import re.muwmix.yuma.constants.CustomDnsUrlKey
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.lyrics.SharedLyricsEngine
import re.muwmix.yuma.ui.theme.ThemeSeedPalette
import re.muwmix.yuma.ui.theme.ThemeSeedPaletteCodec
import re.muwmix.yuma.utils.ProxyUtils
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.get
import re.muwmix.yuma.utils.potoken.BotGuardTokenGenerator
import re.muwmix.yuma.utils.reportException
import re.muwmix.yuma.utils.toPlaybackAuthState
import okhttp3.Dns
import timber.log.Timber
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.net.Proxy
import kotlin.system.exitProcess

internal fun App.initializeDeferredAsync() {
    applicationScope.launch(Dispatchers.IO) {
        try {
            SplashGate.awaitSplashDone(5000L)
            delay(1500L)
            syncUtils.get().trySpotifyAutoSync()
        } catch (e: Exception) {
            Timber.e(e, "Error restoring Spotify auto-sync on app startup")
        }
    }

    applicationScope.launch(Dispatchers.IO) {
        try {
            SplashGate.awaitSplashDone(5000L)
            val filled = musicDatabase.get().fillMissingYouTubeCovers()
            if (filled > 0) Timber.i("Filled the cover of %d YouTube songs saved without one", filled)
        } catch (e: Exception) {
            Timber.w(e, "Could not fill the missing covers")
        }
    }

    applicationScope.launch(Dispatchers.IO) {
        try {
            val locale = java.util.Locale.getDefault()
            val languageTag = locale.toLanguageTag().replace("-Hant", "")
            YouTube.locale = re.muwmix.yuma.innertube.models.YouTubeLocale(
                gl = locale.country.takeIf { it in CountryCodeToName } ?: "US",
                hl = locale.language.takeIf { it in LanguageCodeToName }
                    ?: languageTag.takeIf { it in LanguageCodeToName }
                    ?: "en",
            )
            YouTube.traceLogger = { message ->
                Timber.tag("ArtistItemsTrace").d(message)
            }

            deviceGraphicsClassifier.applyDefaultPresetIfFirstRun()
            val prefs = dataStore.data.first()

            prefs[ContentCountryKey]?.takeIf { it != SYSTEM_DEFAULT }?.let { country ->
                YouTube.locale = YouTube.locale.copy(gl = country)
            }
            prefs[ContentLanguageKey]?.takeIf { it != SYSTEM_DEFAULT }?.let { lang ->
                YouTube.locale = YouTube.locale.copy(hl = lang)
            }

            ProxyUtils.applyYouTubeProxy(
                enabled = prefs[ProxyEnabledKey] == true,
                type = prefs[ProxyTypeKey].toEnum(defaultValue = Proxy.Type.HTTP),
                host = prefs[ProxyHostKey],
                port = prefs[ProxyPortKey],
                username = prefs[ProxyUsernameKey],
                password = prefs[ProxyPasswordKey],
            )
            YouTube.streamBypassProxy = YouTube.proxy != null && prefs[StreamBypassProxyKey] == true

            if (prefs[IpRotationEnabledKey] == true) {
                try {
                    YouTube.enableIpRotation()
                } catch (e: Exception) {
                    reportException(e)
                }
            }

            SharedLyricsEngine.update()

            if (prefs[UseLoginForBrowse] != false) {
                YouTube.useLoginForBrowse = true
            }

            // BotGuard WebView agora inicializa sob demanda (somente quando um stream do YouTube
            // exigir PoToken), evitando ~180 MB de Native/GL RAM e 15+ threads Chromium no boot.

            if (prefs[RandomThemeOnStartupKey] == true) {
                val randomPalette = ThemeSeedPaletteCodec.ThemePalettes.generateRandomPalette()
                val seedPalette =
                    ThemeSeedPalette(
                        primary = randomPalette.primary,
                        secondary = randomPalette.secondary,
                        tertiary = randomPalette.tertiary,
                        neutral = randomPalette.neutral,
                    )
                val encodedPalette = ThemeSeedPaletteCodec.encodeForPreference(seedPalette, "Random")
                dataStore.edit { settings ->
                    settings[CustomThemeColorKey] = encodedPalette
                }
            }

            isInitialized = true
        } catch (e: Exception) {
            Timber.e(e, "Error during deferred initialization")
            reportException(e)
        }
    }

    applicationScope.launch(Dispatchers.IO) {
        var isInitialDnsEmission = true
        dataStore.data
            .map {
                Triple(
                    it[EnableDnsOverHttpsKey] ?: false,
                    it[DnsOverHttpsProviderKey] ?: "Cloudflare",
                    it[CustomDnsUrlKey] ?: "https://",
                )
            }.distinctUntilChanged()
            .collect { (enabled, provider, customUrl) ->
                if (enabled) {
                    val dnsProviderUrls =
                        mapOf(
                            "Google" to "https://dns.google/dns-query",
                            "Cloudflare" to "https://cloudflare-dns.com/dns-query",
                            "AdGuard" to "https://dns.adguard.com/dns-query",
                            "Quad9" to "https://dns.quad9.net/dns-query",
                        )
                    val url = if (provider == "Custom") customUrl else dnsProviderUrls[provider]
                    if (!url.isNullOrBlank() && url.startsWith("https://")) {
                        runCatching {
                            YouTube.dns = YouTube.createDnsOverHttps(url)
                        }
                    } else {
                        YouTube.dns = Dns.SYSTEM
                    }
                } else {
                    YouTube.dns = Dns.SYSTEM
                }
                if (isInitialDnsEmission) {
                    isInitialDnsEmission = false
                } else {
                    SharedLyricsEngine.update()
                }
            }
    }

    applicationScope.launch(Dispatchers.IO) {
        var isInitialAuthEmission = true
        dataStore.data
            .map { it.toPlaybackAuthState() }
            .distinctUntilChanged()
            .collect { authState ->
                val previousFingerprint = YouTube.currentPlaybackAuthState().fingerprint
                YouTube.authState = authState
                if (isInitialAuthEmission) {
                    isInitialAuthEmission = false
                } else if (previousFingerprint != authState.fingerprint) {
                    YTPlayerUtils.clearPlaybackAuthCaches()
                    // Apenas invalida tokens antigos; o WebView do BotGuard só sobe sob demanda
                    // quando algum stream do YouTube realmente exigir PoToken (evita ~800 MB GPU/RAM no boot).
                    BotGuardTokenGenerator.invalidateAll()
                }
            }
    }

    applicationScope.launch(Dispatchers.IO) {
        dataStore.data
            .map { it.toPlaybackAuthState().visitorData }
            .distinctUntilChanged()
            .collect { visitorData ->
                if (!visitorData.isNullOrBlank()) return@collect
                YouTube
                    .visitorData()
                    .onFailure {
                        reportException(it)
                    }.getOrNull()
                    ?.also { newVisitorData ->
                        dataStore.edit { settings ->
                            settings[VisitorDataKey] = newVisitorData
                        }
                    }
            }
    }

    try {
        Thread.setDefaultUncaughtExceptionHandler(
            CrashHandler(
                previous = Thread.getDefaultUncaughtExceptionHandler(),
                lastCrash = CrashHandler.fileStore { File(noBackupFilesDir, "last_crash") },
                showCrash = { throwable -> showDebugActivity(throwable) },
                killProcess = {
                    android.os.Process.killProcess(android.os.Process.myPid())
                    exitProcess(2)
                },
            ),
        )
    } catch (e: Exception) {
        reportException(e)
    }
}

private fun App.showDebugActivity(throwable: Throwable) {
    val sw = StringWriter()
    throwable.printStackTrace(PrintWriter(sw))
    val rawStack = sw.toString()

    val maxPayloadChars = 65_536
    val safeStack = if (rawStack.length > maxPayloadChars) {
        rawStack.take(maxPayloadChars) + "\n\n... [TRUNCATED DUE TO BINDER IPC LIMIT]"
    } else {
        rawStack
    }

    startActivity(
        Intent(this, DebugActivity::class.java).apply {
            putExtra(DebugActivity.EXTRA_STACK_TRACE, safeStack)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        },
    )
    try {
        Thread.sleep(100)
    } catch (_: InterruptedException) {
    }
}
