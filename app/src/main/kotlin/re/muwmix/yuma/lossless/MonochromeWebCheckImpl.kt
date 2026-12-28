/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lossless

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.flaccore.community.MonochromeWebCheck

class MonochromeWebCheckImpl(
    private val context: Context,
) : MonochromeWebCheck {

    override suspend fun run(url: String, tokenField: String): String? {
        if (!url.startsWith("https://")) return null
        if (!isAppInForeground()) return null
        val deferred = CompletableDeferred<String?>()
        val started = CompletableDeferred<Unit>()
        MonochromeWebCheckActivity.begin(
            MonochromeWebCheckActivity.Request(url, tokenField, deferred, started),
        )
        try {
            context.startActivity(
                Intent(context, MonochromeWebCheckActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        } catch (e: Exception) {
            MonochromeWebCheckActivity.abandon(deferred)
            return null
        }
        // Android 10+ pode bloquear silenciosamente startActivity em background sem lançar exceção;
        // aborta cedo se a Activity não abrir em vez de travar o worker por 90s.
        val opened = withTimeoutOrNull(ActivityStartTimeoutMs) { started.await() } != null
        if (!opened) {
            MonochromeWebCheckActivity.abandon(deferred)
            return null
        }
        val result = withTimeoutOrNull(TimeoutMs) { deferred.await() }
        if (result == null) MonochromeWebCheckActivity.finishActive()
        return result
    }

    private fun isAppInForeground(): Boolean =
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
            val pkg = context.packageName
            am.runningAppProcesses.orEmpty().any { proc ->
                proc.processName == pkg &&
                    proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            }
        }.getOrDefault(true)

    private companion object {
        const val ActivityStartTimeoutMs = 3_000L
        const val TimeoutMs = 90_000L
    }
}
