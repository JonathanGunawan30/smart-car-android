package com.jonathangunawan.smartcar.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkSnapshot(
    val isInternetAvailable: Boolean = false,
    val isWifiConnected: Boolean = false,
    val wifiHasInternet: Boolean = false,
    val androidWifiRssiDbm: Int? = null,
    val transportLabel: String = "Offline",
    val wifiNetworkWithoutInternet: Network? = null
)

class NetworkSignalMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _snapshot = MutableStateFlow(readCurrentSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private var registered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _snapshot.value = readCurrentSnapshot()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _snapshot.value = readCurrentSnapshot()
        }

        override fun onLost(network: Network) {
            _snapshot.value = readCurrentSnapshot()
        }
    }

    fun start() {
        if (registered) return
        _snapshot.value = readCurrentSnapshot()
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, networkCallback)
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        runCatching {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        }
        registered = false
    }

    fun refresh() {
        _snapshot.value = readCurrentSnapshot()
    }

    private fun readCurrentSnapshot(): NetworkSnapshot {
        val activeNetwork = connectivityManager.activeNetwork
        val activeCaps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val activeHasInternet = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        var wifiNetwork: Network? = null
        var wifiCaps: NetworkCapabilities? = null
        var anyInternet = activeHasInternet
        var anyCellularInternet = false

        @Suppress("DEPRECATION")
        val allNetworks = connectivityManager.allNetworks
        for (net in allNetworks) {
            val caps = connectivityManager.getNetworkCapabilities(net) ?: continue
            val hasNet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (hasNet) {
                anyInternet = true
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    anyCellularInternet = true
                }
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                wifiNetwork = net
                wifiCaps = caps
            }
        }

        val isWifi = wifiCaps != null
        val wifiHasInternet = wifiCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            wifiCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val rssiDbm = wifiCaps?.let { extractWifiRssi(it) }

        val transportLabel = when {
            isWifi && wifiHasInternet -> "Wi-Fi"
            isWifi && anyCellularInternet -> "Wi-Fi AP + Seluler"
            isWifi -> "Wi-Fi (Lokal)"
            anyCellularInternet -> "Seluler"
            anyInternet -> "Online"
            else -> "Offline"
        }

        return NetworkSnapshot(
            isInternetAvailable = anyInternet,
            isWifiConnected = isWifi,
            wifiHasInternet = wifiHasInternet,
            androidWifiRssiDbm = rssiDbm,
            transportLabel = transportLabel,
            wifiNetworkWithoutInternet = if (isWifi && !wifiHasInternet) wifiNetwork else null
        )
    }

    private fun extractWifiRssi(caps: NetworkCapabilities): Int? {
        val strength = caps.signalStrength
        if (strength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && strength in -120..-1) {
            return strength
        }
        val wifiInfo = caps.transportInfo as? WifiInfo
        val infoRssi = wifiInfo?.rssi
        if (infoRssi != null && infoRssi in -120..-1) {
            return infoRssi
        }
        return null
    }
}
