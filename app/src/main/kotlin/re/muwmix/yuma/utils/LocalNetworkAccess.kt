/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Do Android 17 em diante, falar com outro aparelho da mesma rede exige permissão; antes bastava a de internet. */
internal fun Context.canUseLocalNetwork(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) ==
        PackageManager.PERMISSION_GRANTED

/** Se o endereço fica em outro aparelho da rede local. Um proxy no próprio celular (`127.0.0.1`) não precisa da permissão. */
internal fun isOnLocalNetwork(rawHost: String?): Boolean {
    val host = rawHost?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase().orEmpty()
    if (host == "localhost" || host == "::1" || host.startsWith("127.")) return false
    return AppSecurityPolicies.isAllowedLanSyncHost(host)
}

/** Devolve uma função que roda a ação já com acesso à rede local, pedindo a permissão quando falta. */
@Composable
internal fun rememberLocalNetworkGate(onDenied: () -> Unit): (action: () -> Unit) -> Unit {
    val context = LocalContext.current
    val currentOnDenied by rememberUpdatedState(onDenied)
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            val action = pendingAction
            pendingAction = null
            if (isGranted) action?.invoke() else currentOnDenied()
        }
    return remember(context, launcher) {
        { action ->
            if (context.canUseLocalNetwork()) {
                action()
            } else {
                pendingAction = action
                launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
        }
    }
}
