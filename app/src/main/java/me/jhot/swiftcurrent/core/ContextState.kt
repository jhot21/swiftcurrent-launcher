package me.jhot.swiftcurrent.core

/** The phone's Wi-Fi connection. `network` is the Android `Network.networkHandle` of the connection. */
sealed interface WifiState {
    data object Off : WifiState

    data class Connected(val ssid: String, val bssid: String?, val network: Long) : WifiState

    /** On Wi-Fi, but Android would not say which: location off, no permission, or read from the background. */
    data class Hidden(val network: Long) : WifiState
}

/** An access point a scan saw: its network's name and its lowercase BSSID. */
data class AccessPoint(val ssid: String, val bssid: String)

/**
 * Snapshot of the outside state favorites' conditions are checked against. A null field means unknown
 * (never read, or the last read failed), which is different from an empty set.
 */
data class ContextState(
    /** Addresses of connected Bluetooth devices. Empty when the adapter is off. */
    val connectedBluetooth: Set<String>? = null,
    /** Addresses of paired devices; unknown while the adapter is off. */
    val pairedBluetooth: Set<String>? = null,
    val activeModes: Set<String>? = null,
    val knownModes: Set<String>? = null,
    val wifi: WifiState? = null,
    /** Access points seen recently, strongest first; null when no recent scan says. */
    val nearby: List<AccessPoint>? = null,
) {
    /** A failed read must not blank state we already knew, so each unknown field falls back to [previous]. */
    fun keepingLastKnown(previous: ContextState): ContextState = ContextState(
        connectedBluetooth = connectedBluetooth ?: previous.connectedBluetooth,
        pairedBluetooth = pairedBluetooth ?: previous.pairedBluetooth,
        activeModes = activeModes ?: previous.activeModes,
        knownModes = knownModes ?: previous.knownModes,
        wifi = mergedWifi(previous.wifi),
        // Never the old list: it already lingers for as long as it should.
        nearby = nearby,
    )

    /**
     * A hidden name replaces the old one, or a network left with location off would match for ever. The
     * exception is the same connection as before, where nothing can have changed that we can see.
     */
    private fun mergedWifi(previous: WifiState?): WifiState? {
        val read = wifi ?: return previous
        val known = previous as? WifiState.Connected ?: return read
        return when {
            read is WifiState.Hidden && read.network == known.network -> known
            read is WifiState.Connected && read.bssid == null && read.network == known.network && read.ssid == known.ssid -> known
            else -> read
        }
    }
}
