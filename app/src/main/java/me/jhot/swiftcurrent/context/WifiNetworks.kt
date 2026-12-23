package me.jhot.swiftcurrent.context

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Bundle
import me.jhot.swiftcurrent.core.WifiState
import java.util.concurrent.ConcurrentHashMap

/** Why the network's name cannot be read. */
enum class WifiProblem { NeedsPermission, LocationOff }

/** The phone's Wi-Fi connection. */
interface WifiNetworks {
    /** Null when the read fails. Blocking: never call on the main thread. */
    fun current(): WifiState?

    /**
     * The access points in Android's latest scan, ours or anyone's; it never asks for a new one. Null when
     * it cannot be read. Blocking: never call on the main thread.
     */
    fun scan(): List<Sighting>?

    /** Whether an activity of ours is showing. Android answers [scan] with an empty list otherwise. */
    fun onScreen(): Boolean = true

    /** What stops the name being read, or null. Cheap. */
    fun problem(): WifiProblem?

    /**
     * Calls [onChange] for the life of the process whenever the connection may have changed, and [onScan]
     * whenever Android finishes a scan.
     */
    fun watch(onChange: () -> Unit, onScan: () -> Unit)
}

object NoWifiNetworks : WifiNetworks {
    override fun current(): WifiState? = null
    override fun scan(): List<Sighting>? = null
    override fun problem(): WifiProblem? = null
    override fun watch(onChange: () -> Unit, onScan: () -> Unit) = Unit
}

private const val UNKNOWN_SSID = "<unknown ssid>"
private const val NO_BSSID = "02:00:00:00:00:00"

/** What Android's [ssid] and [bssid] say about the Wi-Fi [network]; a null [network] is no Wi-Fi. */
internal fun wifiState(network: Long?, ssid: String?, bssid: String?): WifiState {
    if (network == null) return WifiState.Off
    // A text name comes in one pair of quotes; anything else in them belongs to the name.
    val name = ssid?.takeUnless { it == UNKNOWN_SSID }?.removeSurrounding("\"")
    if (name.isNullOrEmpty()) return WifiState.Hidden(network)
    return WifiState.Connected(name, bssid?.lowercase()?.takeUnless { it == NO_BSSID }, network)
}

/** A scan result's [timestampUs] is microseconds since boot. Null without a name or an address to match on. */
internal fun sighting(ssid: String?, bssid: String?, level: Int, timestampUs: Long): Sighting? {
    // A hidden network's name is empty, or a run of NULs.
    if (ssid == null || bssid == null || ssid == UNKNOWN_SSID || ssid.all { it == '\u0000' }) return null
    return Sighting(ssid, bssid.lowercase(), level, timestampUs / 1000)
}

internal data class NetworkFacts(val handle: Long, val wifi: Boolean, val vpn: Boolean)

/**
 * The Wi-Fi network among [networks]. A VPN over Wi-Fi also has the transport, and comes and goes while the
 * Wi-Fi stays. [lost] networks can still be listed for a moment after they are gone.
 */
internal fun pickWifi(networks: List<NetworkFacts>, newest: Long?, lost: Set<Long>): Long? {
    val wifi = networks.filter { it.wifi && !it.vpn && it.handle !in lost }.map { it.handle }
    return wifi.firstOrNull { it == newest } ?: wifi.firstOrNull()
}

/**
 * Reads the connection and the latest scan when asked. `allNetworks` and `connectionInfo` are deprecated, and are used anyway: the
 * callback that replaces them hides the name from a launcher in the background and does not resend it.
 */
@Suppress("DEPRECATION")
class DefaultWifiNetworks(context: Context) : WifiNetworks {
    private val app = context.applicationContext
    private val connectivity get() = app.getSystemService(ConnectivityManager::class.java)
    private val wifi get() = app.getSystemService(WifiManager::class.java)

    @Volatile private var newest: Long? = null
    private val lost = ConcurrentHashMap.newKeySet<Long>()

    @Volatile private var started = 0

    init {
        // Created before any activity starts, and lives as long as the process.
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++ }
            override fun onActivityStopped(activity: Activity) { started-- }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun onScreen(): Boolean = started > 0

    @SuppressLint("MissingPermission") // the state permissions are normal ones; a failure lands in the catch
    override fun current(): WifiState? = try {
        connectivity?.let { manager ->
            val facts = manager.allNetworks.mapNotNull { network ->
                manager.getNetworkCapabilities(network)?.let {
                    NetworkFacts(
                        network.networkHandle,
                        wifi = it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                        vpn = it.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                    )
                }
            }
            val handle = pickWifi(facts, newest, lost)
            val info = handle?.let { wifi?.connectionInfo }
            wifiState(handle, info?.ssid, info?.bssid)
        }
    } catch (e: RuntimeException) {
        null
    }

    @SuppressLint("MissingPermission") // problem() checks it, and a late revoke lands in the catch
    override fun scan(): List<Sighting>? = try {
        if (problem() != null) {
            null
        } else {
            wifi?.scanResults?.mapNotNull { sighting(it.SSID, it.BSSID, it.level, it.timestamp) }
        }
    } catch (e: RuntimeException) {
        null
    }

    override fun problem(): WifiProblem? = when {
        app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ->
            WifiProblem.NeedsPermission
        app.getSystemService(LocationManager::class.java)?.isLocationEnabled == false -> WifiProblem.LocationOff
        else -> null
    }

    @SuppressLint("MissingPermission")
    override fun watch(onChange: () -> Unit, onScan: () -> Unit) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            @Volatile private var accessPoint: String? = null

            override fun onAvailable(network: Network) {
                lost.remove(network.networkHandle)
                newest = network.networkHandle
                onChange()
            }

            override fun onLost(network: Network) {
                lost.add(network.networkHandle)
                if (newest == network.networkHandle) newest = null
                onChange()
            }

            // Also fires for signal strength, so only a move to another access point counts.
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val now = try {
                    wifi?.connectionInfo?.bssid
                } catch (e: RuntimeException) {
                    null
                }
                if (now != accessPoint) {
                    accessPoint = now
                    onChange()
                }
            }
        }
        try {
            connectivity?.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                callback,
            )
        } catch (e: RuntimeException) {
            // Conditions are still read on every return Home.
        }
        val scanned = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onScan()
        }
        try {
            app.registerReceiver(scanned, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), Context.RECEIVER_NOT_EXPORTED)
        } catch (e: RuntimeException) {
            // As above.
        }
    }
}
