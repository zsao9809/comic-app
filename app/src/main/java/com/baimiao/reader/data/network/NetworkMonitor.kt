package com.baimiao.reader.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NetworkMonitor(context: Context) {
    private val connectivity = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun readConnectivity(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private val _isOnline = MutableStateFlow(readConnectivity())

    /**
     * Current connectivity, seeded synchronously from the real system state so the first
     * composition never assumes online. Collecting this StateFlow also exposes `.value`
     * synchronously.
     */
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    /** Synchronous snapshot of the current connectivity state. */
    val currentIsOnline: Boolean get() = _isOnline.value

    private val callback = object : ConnectivityManager.NetworkCallback() {
        private fun refresh() {
            _isOnline.value = readConnectivity()
        }

        override fun onAvailable(network: Network) = refresh()

        override fun onLost(network: Network) = refresh()

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) {
            if (connectivity.activeNetwork == network) {
                _isOnline.value = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } else {
                refresh()
            }
        }

        override fun onUnavailable() {
            _isOnline.value = false
        }
    }

    init {
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
        _isOnline.value = readConnectivity()
    }

    /** Unregisters the connectivity callback; the production container keeps one monitor alive. */
    fun close() {
        runCatching { connectivity.unregisterNetworkCallback(callback) }
    }
}
