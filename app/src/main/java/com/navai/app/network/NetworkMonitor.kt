package com.navai.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Interface contract for network connectivity monitoring to support decoupled testing.
 */
interface NetworkStatusProvider {
    val isOnlineFlow: StateFlow<Boolean>
    fun isCurrentlyOnline(): Boolean
    fun startMonitoring()
    fun stopMonitoring()
}

/**
 * Lifecycle-aware monitor tracking validated internet availability using Android ConnectivityManager.
 * Detects network state changes and validates actual internet capability (NET_CAPABILITY_VALIDATED).
 */
class NetworkMonitor(
    private val context: Context,
    private val customProvider: NetworkStatusProvider? = null
) : NetworkStatusProvider {

    private val connectivityManager: ConnectivityManager? =
        try {
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        } catch (_: Exception) {
            null
        }

    private val _isOnlineFlow = MutableStateFlow(checkInitialOnlineState())
    override val isOnlineFlow: StateFlow<Boolean> = _isOnlineFlow.asStateFlow()

    private val isRegistered = AtomicBoolean(false)

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateNetworkStatus()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val isValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            _isOnlineFlow.value = hasInternet && isValidated
        }

        override fun onLost(network: Network) {
            updateNetworkStatus()
        }

        override fun onUnavailable() {
            _isOnlineFlow.value = false
        }
    }

    override fun isCurrentlyOnline(): Boolean {
        if (customProvider != null) return customProvider.isCurrentlyOnline()
        val cm = connectivityManager ?: return false
        return try {
            val activeNetwork = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    override fun startMonitoring() {
        if (customProvider != null) {
            customProvider.startMonitoring()
            return
        }
        val cm = connectivityManager ?: return
        if (isRegistered.compareAndSet(false, true)) {
            try {
                // Register default network callback for validated capability updates
                cm.registerDefaultNetworkCallback(networkCallback)
                updateNetworkStatus()
            } catch (_: Exception) {
                // Fallback for restricted environments
                try {
                    val request = NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build()
                    cm.registerNetworkCallback(request, networkCallback)
                    updateNetworkStatus()
                } catch (_: Exception) {
                    isRegistered.set(false)
                }
            }
        }
    }

    override fun stopMonitoring() {
        if (customProvider != null) {
            customProvider.stopMonitoring()
            return
        }
        val cm = connectivityManager ?: return
        if (isRegistered.compareAndSet(true, false)) {
            try {
                cm.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
                // Ignore if callback was already unregistered by system
            }
        }
    }

    private fun checkInitialOnlineState(): Boolean {
        if (customProvider != null) return customProvider.isCurrentlyOnline()
        return isCurrentlyOnline()
    }

    private fun updateNetworkStatus() {
        _isOnlineFlow.value = isCurrentlyOnline()
    }
}
