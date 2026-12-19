package app.photon.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log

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
    private val tag: String,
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

/**
 * Turns default-network callback updates into "the default network just
 * became validated" events. Capabilities are re-reported for bandwidth and
 * signal changes, so only a transition counts: a new default network
 * becoming validated (including switching back to one used before, which
 * gets no onLost when it merely stops being the default), or the same one
 * being validated again.
 */
internal class DefaultNetworkValidation {
    private var current: Any? = null
    private var validated = false

    /** Returns true when the default network has just become validated. */
    @Synchronized
    fun onCapabilities(network: Any, isValidated: Boolean): Boolean {
        if (network != current) {
            current = network
            validated = false
        }
        val becameValidated = isValidated && !validated
        validated = isValidated
        return becameValidated
    }

    @Synchronized
    fun onLost(network: Any) {
        if (network == current) {
            current = null
            validated = false
        }
    }
}
