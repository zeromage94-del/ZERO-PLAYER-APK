/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.App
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
    private val glanceUpdateAction: (suspend (Context) -> Unit)? = null,
) : GlanceAppWidgetReceiver() {
    constructor() : this(
        scopeProvider = { defaultScope() },
        dispatcher = Dispatchers.Default,
        timeoutMs = UPDATE_TIMEOUT_MS,
        playbackUpdateAction = { appContext ->
            requestPlaybackWidgetUpdateSuspend(appContext)
        },
        glanceUpdateAction = null,
    )

    protected open fun notifySuperOnEnabled(context: Context) {
        super.onEnabled(context)
    }

    override fun onEnabled(context: Context) {
        notifySuperOnEnabled(context)
        launchWidgetWork(context, includeGlanceUpdate = false)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        launchWidgetWork(context, includeGlanceUpdate = true)
    }

    private fun launchWidgetWork(
        context: Context,
        includeGlanceUpdate: Boolean,
    ) {
        val pending = goAsync()
        val appContext = context.applicationContext ?: context
        scopeProvider().launch(dispatcher) {
            try {
                val completed =
                    withTimeoutOrNull(timeoutMs) {
                        if (includeGlanceUpdate) {
                            runGlanceUpdate(appContext)
                        }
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

    private suspend fun runGlanceUpdate(appContext: Context) {
        try {
            val customAction = glanceUpdateAction
            if (customAction != null) {
                customAction(appContext)
            } else {
                glanceAppWidget.updateAll(appContext)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.e(error, "Glance updateAll failed for %s", this::class.java.simpleName)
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
