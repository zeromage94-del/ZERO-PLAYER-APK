package moe.rukamori.archivetune.ui.utils

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat

/** Walks the [ContextWrapper] chain to the hosting [Activity], if any. */
tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

/**
 * True when [permission] was denied and the system will no longer show its dialog
 * ("Don't ask again" / second denial). Only meaningful after at least one request.
 */
fun Context.isPermissionPermanentlyDenied(permission: String): Boolean {
    val activity = findActivity() ?: return false
    return !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
}

/** Opens the Android "App info" screen so the user can grant a permanently denied permission. */
fun Context.openAppDetailsSettings() {
    val intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}
