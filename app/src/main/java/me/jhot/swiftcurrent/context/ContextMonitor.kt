package me.jhot.swiftcurrent.context

import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.core.AccessPoint
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.WifiState
import me.jhot.swiftcurrent.core.orElse
import java.util.concurrent.atomic.AtomicBoolean

/** What a shell without live context sees: nothing known, so conditional favorites stay hidden. */
val NoContextState: StateFlow<ContextState> = MutableStateFlow(ContextState())

/**
 * Holds the last-known Bluetooth, Wi-Fi and Meld state for the process. Each [refresh] re-reads every source and
 * keeps the previous value of any that could not be read, so a failed read never blanks known state.
 */
class ContextMonitor(
    private val meld: MeldModes,
    private val bluetooth: BluetoothDevices,
    private val io: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val wifi: WifiNetworks = NoWifiNetworks,
    private val seen: SeenNetworks = NoSeenNetworks,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    /** Whether any favorite depends on a network being nearby. */
    private val usesNearby: suspend () -> Boolean = { true },
) {
    private val sightings = NearbySightings()
    private val current = MutableStateFlow(ContextState())
    val state: StateFlow<ContextState> = current.asStateFlow()

    // One read at a time, so an older, slower read cannot land after a newer one; and a burst of
    // broadcasts while a read waits collapses into that one read instead of queueing a read each.
    private val reading = Mutex()
    private val queued = AtomicBoolean(false)
    private var expiry: Job? = null

    /** Android scans every few minutes: only worth a read while Home can show the difference. */
    fun onScan() {
        scope.launch(io) {
            if (orElse(false) { wifi.onScreen() && usesNearby() }) refresh()
        }
    }

    fun refresh() {
        if (!queued.compareAndSet(false, true)) return
        scope.launch(io) {
            reading.withLock {
                queued.set(false)
                // Off screen, a scan read comes back empty, which must not count against what was seen.
                val looked = unknownOnFailure { wifi.onScreen() } == true
                val seenNearby = unknownOnFailure { if (looked) wifi.scan() else null }?.let { sightings.update(it, now()) }
                if (looked) expireWith(seenNearby)
                val read = ContextState(
                    connectedBluetooth = unknownOnFailure { bluetooth.connected() },
                    pairedBluetooth = unknownOnFailure { bluetooth.paired() }?.mapTo(HashSet()) { it.address },
                    activeModes = unknownOnFailure { meld.active() }?.toSet(),
                    knownModes = unknownOnFailure { meld.modes() }?.toSet(),
                    wifi = unknownOnFailure { wifi.current() },
                    nearby = seenNearby?.map { AccessPoint(it.ssid, it.bssid) },
                )
                current.update { old -> read.keepingLastKnown(old).let { if (looked) it else it.copy(nearby = old.nearby) } }
                // The read, not the merged state: only a name Android gave just now counts as seen.
                (read.wifi as? WifiState.Connected)?.let { network -> unknownOnFailure { seen.record(network.ssid) } }
            }
        }
    }

    /** Reads again when the newest sighting gets too old, in case nothing else happens before then. */
    private fun expireWith(seenNearby: List<Sighting>?) {
        expiry?.cancel()
        val newest = seenNearby?.maxOf { it.seenAt } ?: return
        expiry = scope.launch {
            delay(newest + NEARBY_WINDOW_MS - now() + 1)
            refresh()
        }
    }

    // Per reader, so one broken source cannot stop the others updating or kill the monitor's scope.
    private inline fun <T> unknownOnFailure(read: () -> T?): T? = orElse(null) {
        read()
    }
}
