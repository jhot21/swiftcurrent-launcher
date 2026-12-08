package me.jhot.swiftcurrent.context

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.orElse
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ContextMonitor"

/** What a shell without live context sees: nothing known, so conditional favorites stay hidden. */
val NoContextState: StateFlow<ContextState> = MutableStateFlow(ContextState())

/**
 * Holds the last-known Bluetooth and Meld state for the process. Each [refresh] re-reads every source and
 * keeps the previous value of any that could not be read, so a failed read never blanks known state.
 */
class ContextMonitor(
    private val meld: MeldModes,
    private val bluetooth: BluetoothDevices,
    private val blockedStore: BlockedPackagesStore,
    private val io: CoroutineDispatcher,
    private val scope: CoroutineScope,
) {
    private val current = MutableStateFlow(ContextState())
    val state: StateFlow<ContextState> = current.asStateFlow()

    private val _restored = MutableStateFlow(false)

    /** True once the first attempt to read the persisted blocked set has finished, failed or not. */
    val restored: StateFlow<Boolean> = _restored.asStateFlow()

    // Opened by any restore attempt so startup can never be held off-screen; set only on success so a
    // failed read is retried by a later refresh.
    private var restoreDone = false

    // One read at a time, so an older, slower read cannot land after a newer one; and a burst of
    // broadcasts while a read waits collapses into that one read instead of queueing a read each.
    private val reading = Mutex()
    private val queued = AtomicBoolean(false)

    fun refresh() {
        if (!queued.compareAndSet(false, true)) return
        scope.launch(io) {
            reading.withLock {
                queued.set(false)
                restoreBlocked()
                // False means Meld is gone or the grant was revoked, which is a real empty answer. An
                // unknown check falls through to blocked(), whose own contract decides.
                val readable = unknownOnFailure { meld.canRead() }
                val blocked = when (readable) {
                    false -> emptySet()
                    else -> unknownOnFailure { meld.blocked() }?.toSet()
                }
                if (blocked != null) current.update { it.copy(blockedPackages = blocked) }
                val read = ContextState(
                    connectedBluetooth = unknownOnFailure { bluetooth.connected() },
                    pairedBluetooth = unknownOnFailure { bluetooth.paired() }?.mapTo(HashSet()) { it.address },
                    activeModes = unknownOnFailure { meld.active() }?.toSet(),
                    knownModes = unknownOnFailure { meld.modes() }?.toSet(),
                    blockedPackages = blocked,
                )
                current.update { read.keepingLastKnown(it) }
                // After publishing, so a slow store cannot hold the state Home draws back.
                if (blocked != null) persist(blocked)
            }
        }
    }

    // Publishes the stored set before any provider query, so Home can draw its first frames with the
    // right apps hidden. A store that throws still opens the startup gate; only success stops the retry.
    private suspend fun restoreBlocked() {
        if (restoreDone) return
        val stored: Set<String>? = try {
            blockedStore.read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Startup still proceeds, and a later refresh retries because restoreDone stays false.
            _restored.value = true
            return
        }
        restoreDone = true
        if (stored != null) current.update { it.copy(blockedPackages = stored) }
        _restored.value = true
    }

    // A write failure must not fail the refresh; the set in memory is still the right one.
    private suspend fun persist(blocked: Set<String>) {
        try {
            blockedStore.write(blocked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "blocked packages could not be persisted", e)
        }
    }

    // Per reader, so one broken source cannot stop the others updating or kill the monitor's scope.
    private inline fun <T> unknownOnFailure(read: () -> T?): T? = orElse(null) {
        read()
    }
}
