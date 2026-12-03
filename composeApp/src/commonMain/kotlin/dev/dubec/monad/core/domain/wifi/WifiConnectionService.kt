package dev.dubec.monad.core.domain.wifi

/**
 * Custom WiFi connection service with better error handling
 * Based on analysis of kmm-wifi-connect library with improvements
 */

enum class WifiSecurityType {
    WPA2,
    WPA3,
    WEP,
    OPEN
}

sealed class WifiError {
    data object WrongPassword : WifiError()
    data object NetworkNotFound : WifiError()
    data object UserCancelled : WifiError()
    data object Timeout : WifiError()
    data object BluetoothConflict : WifiError()
    data object PermissionDenied : WifiError()
    data class Unknown(val message: String) : WifiError()
}

/**
 * Platform-specific WiFi connection service
 */
expect class WifiConnectionService() {
    /**
     * Connect to a WiFi network
     *
     * @param ssid Network name
     * @param password Network password (null for open networks)
     * @param securityType Security type of the network
     * @param joinOnce iOS only: a temporary join whose lifetime Apple ties to this app
     *   (`NEHotspotConfiguration.joinOnce`). The open-day lab network uses it, because a saved
     *   network with no internet would follow a visitor's phone home and be rejoined in the library
     *   long after the event. Android's `WifiNetworkSpecifier` request is always app-scoped, so the
     *   flag changes nothing there.
     * @return Result with success or specific error
     */
    suspend fun connect(
        ssid: String,
        password: String?,
        securityType: WifiSecurityType,
        joinOnce: Boolean = false,
    ): Result<Unit>

    /**
     * Forget the configuration this app created for [ssid]. iOS removes it, which also leaves the
     * network when the phone is on it. Android releases the app-scoped network request.
     */
    suspend fun forget(ssid: String): Result<Unit>

    /**
     * Disconnect from current WiFi network
     */
    suspend fun disconnect(): Result<Unit>

    /**
     * Get currently connected WiFi SSID
     */
    suspend fun getCurrentSsid(): String?
}
