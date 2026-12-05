package app.tunvio.data.network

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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    /**
     * Synchronous check on whether a usable internet connection is present.
     */
    fun isCurrentlyConnected(): Boolean = runCatching {
        val cm = connectivityManager ?: return@runCatching false
        val activeNetwork = cm.activeNetwork ?: return@runCatching false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return@runCatching false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    /**
     * Stable identity of the currently active network, built from its link
     * properties (interface, addresses, DNS servers). Two moments on the
     * same Wi-Fi or the same mobile APN produce the same string; switching
     * networks changes it. Stream resolution keys its caches by this value
     * because a signed URL minted on one network's route is not valid
     * currency on another's.
     */
    fun currentNetworkIdentity(): String = runCatching {
        val cm = connectivityManager ?: return@runCatching IDENTITY_UNKNOWN
        val network = cm.activeNetwork ?: return@runCatching IDENTITY_OFFLINE
        val props = cm.getLinkProperties(network) ?: return@runCatching IDENTITY_UNKNOWN
        buildString {
            append(props.interfaceName ?: "net")
            props.linkAddresses.forEach { link -> append('|').append(link.address?.hostAddress) }
            props.dnsServers.forEach { dns -> append('|').append(dns.hostAddress) }
        }
    }.getOrDefault(IDENTITY_UNKNOWN)

    /**
     * Synchronous check on whether the active network is cellular/metered mobile data.
     */
    fun isOnCellular(): Boolean = runCatching {
        val cm = connectivityManager ?: return@runCatching false
        val activeNetwork = cm.activeNetwork ?: return@runCatching false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return@runCatching false
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }.getOrDefault(false)

    /**
     * Hot reactive state flow emitting true when online and false when offline.
     */
    val isOnline: StateFlow<Boolean> = callbackFlow {
        val cm = connectivityManager
        if (cm == null) {
            trySend(false)
            awaitClose { }
            return@callbackFlow
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isCurrentlyConnected())
            }

            override fun onLost(network: Network) {
                trySend(isCurrentlyConnected())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                trySend(hasInternet && isCurrentlyConnected())
            }
        }

        trySend(isCurrentlyConnected())

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        runCatching {
            cm.registerNetworkCallback(request, callback)
        }

        awaitClose {
            runCatching {
                cm.unregisterNetworkCallback(callback)
            }
        }
    }
        .distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = isCurrentlyConnected(),
        )

    private companion object {
        const val IDENTITY_UNKNOWN = "unknown"
        const val IDENTITY_OFFLINE = "offline"
    }
}
