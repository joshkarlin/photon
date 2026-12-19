package app.photon.signal.receiver

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import app.photon.signal.SignalMessageReceiver
import app.photon.signal.DefaultNetworkValidation

/**
 * Reports when the default network becomes validated (internet reachable):
 * WiFi or mobile data came back, or one took over from the other. A
 * connection made on the old network can't be trusted after that, so each
 * platform reconnects. [onValidated]'s `initial` is true for the first
 * report after [start], which is usually the network that was already
 * there, not a change. Registered while a session runs; [stop] unregisters.
 */
internal class NetworkMonitor(
    context: Context,
    private val tag: String = SignalMessageReceiver.TAG,
    private val onValidated: (initial: Boolean) -> Unit,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    fun start() {
        if (callback != null) return
        val networks = DefaultNetworkValidation()
        var reported = false
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (!networks.onCapabilities(network, validated)) return
                val initial = !reported
                reported = true
                Log.i(tag, "Default network validated: ${transport(capabilities)}${if (initial) " (at start)" else ""}")
                onValidated(initial)
            }

            override fun onLost(network: Network) = networks.onLost(network)
        }
        try {
            connectivity.registerDefaultNetworkCallback(cb)
            callback = cb
        } catch (e: RuntimeException) {
            // Without it the receiver still reconnects, on its backoff alone.
            Log.w(tag, "Couldn't watch network changes: ${e.message}")
        }
    }

    @Synchronized
    fun stop() {
        val cb = callback ?: return
        callback = null
        try {
            connectivity.unregisterNetworkCallback(cb)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
    }
}

private fun transport(capabilities: NetworkCapabilities): String = when {
    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
    else -> "other"
}
