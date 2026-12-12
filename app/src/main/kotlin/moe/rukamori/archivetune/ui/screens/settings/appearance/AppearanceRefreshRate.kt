/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * Asks for [targetFps] while [isEnabled]. To be used once, at the root of the app: the request ends when it
 * leaves the screen. Disabled, it changes nothing, and the system chooses the rate.
 */
@Composable
fun ApplyRefreshRate(
    isEnabled: Boolean,
    targetFps: Float,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }

    DisposableEffect(view, activity, isEnabled, targetFps) {
        val restore = if (isEnabled) requestRefreshRate(view, activity, targetFps) else null
        onDispose { restore?.invoke() }
    }
}

@Composable
fun rememberSupportedHighestFps(): Float {
    val view = LocalView.current

    return remember(view) {
        val display = view.display
        display?.supportedModes
            ?.maxOfOrNull { mode -> mode.refreshRate }
            ?: display?.refreshRate
            ?: AppearanceContract.DEFAULT_STANDARD_REFRESH_RATE_FPS
    }
}

/** Returns what undoes the request. */
private fun requestRefreshRate(
    view: View,
    activity: Activity?,
    fps: Float,
): () -> Unit {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        view.requestedFrameRate = fps
        return { view.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT }
    }
    val window = activity?.window ?: return {}
    val previous = window.attributes.preferredRefreshRate
    window.attributes = window.attributes.apply { preferredRefreshRate = fps }
    return { window.attributes = window.attributes.apply { preferredRefreshRate = previous } }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
