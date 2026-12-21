package com.bluebird.drone.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * Watches for the active Wi-Fi network WITHOUT requiring internet access.
 *
 * When a phone joins an ESP32 SoftAP ("DRONE_CONTROLLER"), Android normally
 * routes HTTP traffic over mobile data because the AP has no internet.
 * Binding OkHttp's SocketFactory to the Wi-Fi Network guarantees control
 * packets always go straight to 192.168.4.1 even if mobile data is on.
 */
class WifiNetworkBinder(
    context: Context,
    private val onWifiNetworkChanged: (Network?) -> Unit
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Volatile
    private var currentNetwork: Network? = null
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            currentNetwork = network
            onWifiNetworkChanged(network)
        }

        override fun onLost(network: Network) {
            if (currentNetwork == network) {
                currentNetwork = null
                onWifiNetworkChanged(null)
            }
        }
    }

    fun start() {
        if (registered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            connectivityManager.registerNetworkCallback(request, callback)
            registered = true
        } catch (_: SecurityException) {
            onWifiNetworkChanged(null)
        }
    }

    fun stop() {
        if (!registered) return
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
        registered = false
        currentNetwork = null
    }
}
