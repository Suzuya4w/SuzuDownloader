package com.suzu.downloader.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class BoundNetworks(
    val wifiNetwork: Network,
    val cellularNetwork: Network,
    val cleanup: () -> Unit,
)

/**
 * Akselerasi Jaringan Ganda (Wi-Fi + Data Seluler Bonding).
 * Meminta jalur data seluler paralel saat perangkat tersambung ke Wi-Fi via ConnectivityManager,
 * mengikat socket ke interface masing-masing, dan memastikan unregister callback selalu tereksekusi.
 */
object DualNetworkBinder {

    /**
     * Memeriksa apakah Wi-Fi aktif dan mencoba meminta jalur Seluler paralel.
     * Mengembalikan null jika Wi-Fi tidak aktif, data seluler mati, izin tidak ada, atau timeout.
     */
    suspend fun acquireWifiAndCellular(
        context: Context,
        timeoutMs: Long = 3500L,
        onCellularLost: (() -> Unit)? = null,
    ): BoundNetworks? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null

        val activeNetwork = cm.activeNetwork ?: return null
        val activeCaps = cm.getNetworkCapabilities(activeNetwork) ?: return null

        // Hanya aktifkan bonding jika koneksi utama saat ini adalah Wi-Fi
        if (!activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return null
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        var registeredCallback: ConnectivityManager.NetworkCallback? = null

        val cellularNetwork = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Network?> { continuation ->
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (continuation.isActive) {
                            continuation.resume(network)
                        }
                    }

                    override fun onUnavailable() {
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }

                    override fun onLost(network: Network) {
                        onCellularLost?.invoke()
                    }
                }
                registeredCallback = callback

                try {
                    cm.requestNetwork(request, callback)
                } catch (_: SecurityException) {
                    if (continuation.isActive) continuation.resume(null)
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                }

                continuation.invokeOnCancellation {
                    try {
                        cm.unregisterNetworkCallback(callback)
                    } catch (_: Exception) {}
                }
            }
        }

        val callbackToKeep = registeredCallback
        if (cellularNetwork == null || callbackToKeep == null) {
            if (callbackToKeep != null) {
                try {
                    cm.unregisterNetworkCallback(callbackToKeep)
                } catch (_: Exception) {}
            }
            return null
        }

        return BoundNetworks(
            wifiNetwork = activeNetwork,
            cellularNetwork = cellularNetwork,
            cleanup = {
                try {
                    cm.unregisterNetworkCallback(callbackToKeep)
                } catch (_: Exception) {}
            }
        )
    }
}
