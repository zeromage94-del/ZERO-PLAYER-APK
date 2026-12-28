/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.App
import timber.log.Timber

/**
 * Classe base para receivers de widgets de reprodução que protege o ciclo de vida do
 * [android.content.BroadcastReceiver] com [goAsync], timeout limitado e escopo compartilhado,
 * evitando vazamento de [CoroutineScope] e encerramento prematuro pelo sistema.
 */
abstract class BasePlaybackWidgetReceiver internal constructor(
    private val scopeProvider: () -> CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val timeoutMs: Long = UPDATE_TIMEOUT_MS,
    private val playbackUpdateAction: suspend (Context) -> Unit = { appContext ->
        requestPlaybackWidgetUpdateSuspend(appContext)
    },
) : GlanceAppWidgetReceiver() {
    @OptIn(androidx.glance.ExperimentalGlanceApi::class)
    override val coroutineContext: CoroutineContext
        get() = dispatcher

    constructor() : this(
        scopeProvider = { defaultScope() },
        dispatcher = Dispatchers.Default,
        timeoutMs = UPDATE_TIMEOUT_MS,
        playbackUpdateAction = { appContext ->
            requestPlaybackWidgetUpdateSuspend(appContext)
        },
    )

    protected open fun notifySuperOnEnabled(context: Context) {
        super.onEnabled(context)
    }

    override fun onEnabled(context: Context) {
        notifySuperOnEnabled(context)
        launchWidgetWork(context, useGoAsync = true)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // Delega a atualização dos IDs pedidos ao GlanceAppWidgetReceiver (que já usa goAsync próprio
        // e mantém a sessão Glance íntegra, evitando chamadas duplicadas e MissingSuperCall).
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        launchWidgetWork(context, useGoAsync = false)
    }

    private fun launchWidgetWork(
        context: Context,
        useGoAsync: Boolean,
    ) {
        val pending = if (useGoAsync) goAsync() else null
        val appContext = context.applicationContext ?: context
        scopeProvider().launch(dispatcher) {
            try {
                val completed =
                    withTimeoutOrNull(timeoutMs) {
                        playbackUpdateAction(appContext)
                        true
                    }
                if (completed == null) {
                    Timber.w("Widget update timed out after %dms for %s", timeoutMs, this@BasePlaybackWidgetReceiver::class.java.simpleName)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.e(error, "Widget update failed for %s", this@BasePlaybackWidgetReceiver::class.java.simpleName)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        internal const val UPDATE_TIMEOUT_MS = 8_000L

        private val fallbackScope: CoroutineScope by lazy {
            CoroutineScope(SupervisorJob() + Dispatchers.Default)
        }

        internal fun defaultScope(): CoroutineScope =
            App.applicationScopeOrNull() ?: fallbackScope
    }
}
