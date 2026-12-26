/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */
package re.muwmix.yuma.obfuscator

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.cipher.PlayerScriptProvider
import re.muwmix.yuma.cipher.RawPlayerScript
import java.io.File
import java.net.Proxy

class MoriPlayerScriptProvider internal constructor(
    private val client: PlayerScriptClient,
    private val store: CipherArtifactStore,
    private val rawCacheDirectory: File? = null,
    private val refreshIntervalMillis: Long = MORI_CIPHER_REFRESH_INTERVAL_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val fetcher: suspend (String?) -> PlayerScript = { vid -> client.fetch(vid) {} },
) : PlayerScriptProvider {

    constructor(
        cacheDirectory: File,
        proxyProvider: () -> Proxy?,
        refreshIntervalMillis: Long = MORI_CIPHER_REFRESH_INTERVAL_MILLIS,
        clock: () -> Long = System::currentTimeMillis,
    ) : this(
        client = PlayerScriptClient(proxyProvider),
        store = CipherArtifactStore(cacheDirectory),
        rawCacheDirectory = cacheDirectory,
        refreshIntervalMillis = refreshIntervalMillis,
        clock = clock,
    )

    private class CachedEntry(
        val script: RawPlayerScript,
        val fetchedAtMillis: Long,
    )

    @Volatile
    private var memoryEntry: CachedEntry? = null
    private val mutex = Mutex()
    private var activeFetch: CompletableDeferred<RawPlayerScript>? = null

    override suspend fun getPlayerScript(videoId: String): RawPlayerScript =
        withContext(Dispatchers.IO) {
            while (true) {
                val now = clock()
                memoryEntry?.takeIf { now - it.fetchedAtMillis < refreshIntervalMillis }?.let {
                    return@withContext it.script
                }

                val (deferred, isInitiator) = mutex.withLock {
                    val currentNow = clock()
                    memoryEntry?.takeIf { currentNow - it.fetchedAtMillis < refreshIntervalMillis }?.let {
                        return@withContext it.script
                    }
                    activeFetch?.takeIf { !it.isCompleted }?.let { return@withLock it to false }
                    CompletableDeferred<RawPlayerScript>().also { activeFetch = it } to true
                }

                if (!isInitiator) {
                    try {
                        return@withContext deferred.await()
                    } catch (cancellation: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        continue
                    }
                }

                try {
                    val diskNow = clock()
                    readRawDiskCache(diskNow)?.let { cached ->
                        memoryEntry = cached
                        clearActiveFetch(deferred)
                        deferred.complete(cached.script)
                        return@withContext cached.script
                    }

                    val artifact = store.read()
                    if (
                        artifact != null &&
                        artifact.playerJavaScript.isNotBlank() &&
                        diskNow - artifact.plan.createdAtMillis < refreshIntervalMillis
                    ) {
                        val script = RawPlayerScript(
                            playerId = artifact.plan.playerId,
                            source = artifact.playerJavaScript,
                            url = artifact.plan.playerUrl,
                        )
                        memoryEntry = CachedEntry(script, artifact.plan.createdAtMillis)
                        clearActiveFetch(deferred)
                        deferred.complete(script)
                        return@withContext script
                    }

                    val fetched = fetcher(videoId)
                    val fetchedAt = clock()
                    val script = RawPlayerScript(
                        playerId = fetched.playerId,
                        source = fetched.source,
                        url = fetched.url,
                    )
                    writeRawDiskCache(script, fetchedAt)
                    memoryEntry = CachedEntry(script, fetchedAt)
                    clearActiveFetch(deferred)
                    deferred.complete(script)
                    return@withContext script
                } catch (throwable: Throwable) {
                    clearActiveFetch(deferred)
                    deferred.completeExceptionally(throwable)
                    throw throwable
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }

    private suspend fun clearActiveFetch(deferred: CompletableDeferred<RawPlayerScript>) {
        withContext(NonCancellable) {
            mutex.withLock {
                if (activeFetch === deferred) {
                    activeFetch = null
                }
            }
        }
    }

    private fun readRawDiskCache(nowMillis: Long): CachedEntry? {
        val dir = rawCacheDirectory ?: return null
        val metaFile = File(dir, RAW_SCRIPT_META_FILE)
        val jsFile = File(dir, RAW_SCRIPT_JS_FILE)
        if (!metaFile.isFile || !jsFile.isFile) return null
        return runCatching {
            val lines = metaFile.readLines(Charsets.UTF_8)
            if (lines.size < 3) return null
            val fetchedAt = lines[0].toLongOrNull() ?: return null
            if (nowMillis - fetchedAt >= refreshIntervalMillis) return null
            val playerId = lines[1].takeIf(String::isNotBlank) ?: return null
            val url = lines[2].takeIf(String::isNotBlank) ?: return null
            val source = jsFile.readText(Charsets.UTF_8).takeIf(String::isNotBlank) ?: return null
            CachedEntry(RawPlayerScript(playerId = playerId, source = source, url = url), fetchedAt)
        }.getOrNull()
    }

    private fun writeRawDiskCache(script: RawPlayerScript, fetchedAtMillis: Long) {
        val dir = rawCacheDirectory ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val jsTmp = File(dir, "$RAW_SCRIPT_JS_FILE.tmp")
            val jsTarget = File(dir, RAW_SCRIPT_JS_FILE)
            jsTmp.writeText(script.source, Charsets.UTF_8)
            if (!jsTmp.renameTo(jsTarget)) {
                jsTarget.writeText(script.source, Charsets.UTF_8)
                jsTmp.delete()
            }
            val metaTmp = File(dir, "$RAW_SCRIPT_META_FILE.tmp")
            val metaTarget = File(dir, RAW_SCRIPT_META_FILE)
            metaTmp.writeText("$fetchedAtMillis\n${script.playerId}\n${script.url}\n", Charsets.UTF_8)
            if (!metaTmp.renameTo(metaTarget)) {
                metaTarget.writeText("$fetchedAtMillis\n${script.playerId}\n${script.url}\n", Charsets.UTF_8)
                metaTmp.delete()
            }
        }
    }

    private companion object {
        const val RAW_SCRIPT_META_FILE = "quickjs_player_script.meta"
        const val RAW_SCRIPT_JS_FILE = "quickjs_player_script.js"
    }
}
