/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.extensions

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import timber.log.Timber

fun <T> Flow<T>.collect(
    scope: CoroutineScope,
    action: suspend (value: T) -> Unit,
) {
    scope.launch {
        collect(action)
    }
}

fun <T> Flow<T>.collectLatest(
    scope: CoroutineScope,
    action: suspend (value: T) -> Unit,
) {
    scope.launch {
        collectLatest(action)
    }
}

/**
 * Handler para coroutines de fundo (playback, widgets) cuja falha não deve derrubar o app: a exceção
 * não sobe, mas fica registrada. CancellationException é o fim normal de uma coroutine e não é logada.
 */
val SilentHandler =
    CoroutineExceptionHandler { context, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        Timber.e(throwable, "Unhandled coroutine failure in %s", context[CoroutineName]?.name ?: "background job")
    }
