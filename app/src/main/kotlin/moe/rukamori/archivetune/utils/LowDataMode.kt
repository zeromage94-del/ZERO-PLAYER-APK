/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.getSystemService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import moe.rukamori.archivetune.constants.LowDataModeKey

fun Context.isLowDataModeActive(): Boolean = isLowDataModeActive(dataStore.get(LowDataModeKey, false))

fun Context.isLowDataModeActive(enabled: Boolean): Boolean {
    if (!enabled) return false
    val connectivityManager = applicationContext.getSystemService<ConnectivityManager>() ?: return false
    val activeNetwork = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
    return connectivityManager.isActiveNetworkMetered ||
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
}

@Composable
fun rememberLowDataModeActive(): Boolean {
    val enabled by rememberPreference(LowDataModeKey, false)
    return rememberLowDataModeActive(enabled)
}

@Composable
fun rememberLowDataModeActive(enabled: Boolean): Boolean {
    val appContext = LocalContext.current.applicationContext
    val active by produceState(initialValue = false, key1 = appContext, key2 = enabled) {
        if (!enabled) {
            value = false
            return@produceState
        }
        lowDataModeFlow(appContext).collect { value = it }
    }
    return active
}

private fun lowDataModeFlow(appContext: Context) =
    callbackFlow {
        val connectivityManager = appContext.getSystemService<ConnectivityManager>()
        if (connectivityManager == null) {
            trySend(false)
            close()
            return@callbackFlow
        }

        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    trySend(appContext.isLowDataModeActive(enabled = true))
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    trySend(appContext.isLowDataModeActive(enabled = true))
                }

                override fun onLost(network: Network) {
                    trySend(appContext.isLowDataModeActive(enabled = true))
                }
            }

        trySend(appContext.isLowDataModeActive(enabled = true))
        val request =
            NetworkRequest
                .Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

        val registered =
            runCatching {
                connectivityManager.registerNetworkCallback(request, callback)
                true
            }.getOrDefault(false)

        awaitClose {
            if (registered) {
                runCatching {
                    connectivityManager.unregisterNetworkCallback(callback)
                }
            }
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
