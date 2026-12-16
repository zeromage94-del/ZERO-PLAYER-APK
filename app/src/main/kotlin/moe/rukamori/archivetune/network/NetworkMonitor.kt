/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import javax.inject.Inject
import javax.inject.Singleton

internal interface NetworkEvents<T> {
    fun onCapabilitiesChanged(
        network: T,
        isValidatedInternet: Boolean,
    )

    fun onLost(network: T)
}

internal class ValidatedNetworkRegistry<T>(
    initialValidatedNetworks: Set<T> = emptySet(),
) {
    private val validatedNetworks = initialValidatedNetworks.toMutableSet()

    @Synchronized
    fun isOnline(): Boolean = validatedNetworks.isNotEmpty()

    @Synchronized
    fun onCapabilitiesChanged(
        network: T,
        isValidatedInternet: Boolean,
    ): Boolean {
        if (isValidatedInternet) {
            validatedNetworks += network
        } else {
            validatedNetworks -= network
        }
        return validatedNetworks.isNotEmpty()
    }

    @Synchronized
    fun onLost(network: T): Boolean {
        validatedNetworks -= network
        return validatedNetworks.isNotEmpty()
    }
}

internal fun <T> validatedNetworkStatusFlow(
    initialValidatedNetworks: () -> Set<T> = { emptySet() },
    register: (NetworkEvents<T>) -> AutoCloseable,
): Flow<Boolean> =
    callbackFlow {
        val registry = ValidatedNetworkRegistry(initialValidatedNetworks())
        trySend(registry.isOnline())

        val handle =
            register(
                object : NetworkEvents<T> {
                    override fun onCapabilitiesChanged(
                        network: T,
                        isValidatedInternet: Boolean,
                    ) {
                        trySend(registry.onCapabilitiesChanged(network, isValidatedInternet))
                    }

                    override fun onLost(network: T) {
                        trySend(registry.onLost(network))
                    }
                },
            )

        awaitClose {
            handle.close()
        }
    }.distinctUntilChanged()

@Singleton
class NetworkMonitor
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val connectivityManager: ConnectivityManager? =
            runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()

        private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val isOnline: Flow<Boolean> =
            validatedNetworkStatusFlow(initialValidatedNetworks = ::currentValidatedNetworks) { events ->
                val cm = connectivityManager ?: return@validatedNetworkStatusFlow AutoCloseable {}
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            events.onCapabilitiesChanged(
                                network = network,
                                isValidatedInternet = networkCapabilities.isValidatedInternet(),
                            )
                        }

                        override fun onLost(network: Network) {
                            events.onLost(network)
                        }
                    }

                val request =
                    NetworkRequest
                        .Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build()

                runCatching {
                    cm.registerNetworkCallback(request, callback)
                }

                AutoCloseable {
                    runCatching {
                        cm.unregisterNetworkCallback(callback)
                    }
                }
            }.flowOn(Dispatchers.IO)
                .shareIn(
                    scope = monitorScope,
                    started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
                    replay = 1,
                )

        private fun currentValidatedNetworks(): Set<Network> {
            val cm = connectivityManager ?: return emptySet()
            val activeNetwork = cm.activeNetwork ?: return emptySet()
            val capabilities = cm.getNetworkCapabilities(activeNetwork)
            return if (capabilities.isValidatedInternet()) {
                setOf(activeNetwork)
            } else {
                emptySet()
            }
        }
    }

private fun NetworkCapabilities?.isValidatedInternet(): Boolean =
    this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
        this.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

/**
 * Emits once whenever connectivity transitions from offline (`false`) back to online (`true`).
 */
fun Flow<Boolean>.onNetworkReconnected(): Flow<Unit> =
    flow {
        var wasOffline = false
        distinctUntilChanged().collect { online ->
            if (!online) {
                wasOffline = true
            } else if (wasOffline) {
                wasOffline = false
                emit(Unit)
            }
        }
    }
