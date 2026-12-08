package me.jhot.swiftcurrent.context

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.core.ContextState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ContextMonitorTest {
    private val a = "AA:BB:CC:DD:EE:01"
    private val b = "AA:BB:CC:DD:EE:02"

    private class FakeMeld : MeldModes {
        @Volatile var modes: List<String>? = null

        @Volatile var active: List<String>? = null

        @Volatile var blocked: List<String>? = null

        @Volatile var canRead = true

        /** Called at the start of [blocked], so a test can see what was published before the query. */
        @Volatile var onBlocked: (() -> Unit)? = null

        @Volatile var fails = false
        val activeReads = java.util.concurrent.atomic.AtomicInteger()
        override fun modes(): List<String>? = if (fails) throw SecurityException("denied") else modes
        override fun active(): List<String>? {
            activeReads.incrementAndGet()
            return if (fails) throw SecurityException("denied") else active
        }
        override fun blocked(): List<String>? {
            onBlocked?.invoke()
            return if (fails) throw SecurityException("denied") else blocked
        }
        override fun canRead() = canRead
    }

    private class FakeBlockedStore(@Volatile var stored: Set<String>? = null) : BlockedPackagesStore {
        @Volatile var failRead = false

        @Volatile var failWrite = false

        val writes = java.util.concurrent.CopyOnWriteArrayList<Set<String>>()
        override suspend fun read(): Set<String>? {
            if (failRead) throw java.io.IOException("disk")
            return stored
        }
        override suspend fun write(packages: Set<String>) {
            if (failWrite) throw java.io.IOException("disk")
            stored = packages
            writes += packages
        }
    }

    private class FakeBluetooth : BluetoothDevices {
        @Volatile var paired: List<PairedDevice>? = null

        @Volatile var connected: Set<String>? = null

        @Volatile var fails = false
        override fun paired(): List<PairedDevice>? = if (fails) throw IllegalStateException("binder died") else paired
        override fun connected(): Set<String>? = if (fails) throw IllegalStateException("binder died") else connected
    }

    private val meld = FakeMeld()
    private val bluetooth = FakeBluetooth()

    private fun TestScope.monitor(store: BlockedPackagesStore = FakeBlockedStore()) =
        ContextMonitor(meld, bluetooth, store, StandardTestDispatcher(testScheduler), this)

    private fun TestScope.refreshed(monitor: ContextMonitor): ContextState {
        monitor.refresh()
        advanceUntilIdle()
        return monitor.state.value
    }

    @Test
    fun refresh_publishes_what_the_readers_return() = runTest {
        meld.modes = listOf("Home", "Work")
        meld.active = listOf("Work")
        bluetooth.paired = listOf(PairedDevice(a, "Earbuds"), PairedDevice(b, "Car"))
        bluetooth.connected = setOf(a)

        assertEquals(
            ContextState(
                connectedBluetooth = setOf(a),
                pairedBluetooth = setOf(a, b),
                activeModes = setOf("Work"),
                knownModes = setOf("Home", "Work"),
            ),
            refreshed(monitor()),
        )
    }

    @Test
    fun a_null_read_keeps_the_last_known_value() = runTest {
        val monitor = monitor()
        meld.modes = listOf("Work")
        meld.active = listOf("Work")
        bluetooth.paired = listOf(PairedDevice(a, "Earbuds"))
        bluetooth.connected = setOf(a)
        val known = refreshed(monitor)

        meld.modes = null
        meld.active = null
        bluetooth.paired = null
        bluetooth.connected = null

        assertEquals(known, refreshed(monitor))
    }

    @Test
    fun first_read_null_leaves_the_field_null() = runTest {
        bluetooth.connected = setOf(a)

        val state = refreshed(monitor())

        assertEquals(setOf(a), state.connectedBluetooth)
        assertNull(state.pairedBluetooth)
        assertNull(state.activeModes)
        assertNull(state.knownModes)
    }

    @Test
    fun meld_active_is_never_defaulted_to_empty_on_null() = runTest {
        val monitor = monitor()
        meld.active = listOf("Work")
        refreshed(monitor)

        meld.active = null
        assertEquals(setOf("Work"), refreshed(monitor).activeModes)

        // A real empty answer is different: no modes in effect.
        meld.active = emptyList()
        assertEquals(emptySet<String>(), refreshed(monitor).activeModes)
    }

    @Test
    fun adapter_off_publishes_an_empty_connected_set_and_keeps_last_known_paired() = runTest {
        val monitor = monitor()
        bluetooth.paired = listOf(PairedDevice(a, "Earbuds"), PairedDevice(b, "Car"))
        bluetooth.connected = setOf(a)
        refreshed(monitor)

        bluetooth.paired = null
        bluetooth.connected = emptySet()
        val state = refreshed(monitor)

        assertEquals(emptySet<String>(), state.connectedBluetooth)
        assertEquals(setOf(a, b), state.pairedBluetooth)
    }

    @Test
    fun a_reader_that_throws_is_treated_as_unknown_and_the_other_reader_still_updates() = runTest {
        val monitor = monitor()
        meld.active = listOf("Work")
        bluetooth.connected = setOf(a)
        refreshed(monitor)

        meld.fails = true
        bluetooth.connected = setOf(b)
        val state = refreshed(monitor)

        assertEquals(setOf("Work"), state.activeModes)
        assertEquals(setOf(b), state.connectedBluetooth)

        // The monitor survived the failure and still reads.
        meld.fails = false
        meld.active = listOf("Home")
        assertEquals(setOf("Home"), refreshed(monitor).activeModes)
    }

    @Test
    fun a_burst_of_refreshes_before_the_read_starts_collapses_into_one_read() = runTest {
        val monitor = monitor()
        meld.active = listOf("Work")

        repeat(5) { monitor.refresh() }
        advanceUntilIdle()

        assertEquals(1, meld.activeReads.get())
        assertEquals(setOf("Work"), monitor.state.value.activeModes)

        // Once that read has run, the next nudge reads again.
        refreshed(monitor)
        assertEquals(2, meld.activeReads.get())
    }

    @Test
    fun blocked_is_published_and_persisted() = runTest {
        meld.blocked = listOf("pkg.blocked")
        val store = FakeBlockedStore()
        val state = refreshed(monitor(store))
        assertEquals(setOf("pkg.blocked"), state.blockedPackages)
        assertEquals(listOf(setOf("pkg.blocked")), store.writes)
    }

    @Test
    fun a_null_blocked_read_keeps_the_last_set_and_writes_nothing() = runTest {
        val store = FakeBlockedStore()
        val monitor = monitor(store)
        meld.blocked = listOf("pkg.blocked")
        refreshed(monitor)
        meld.blocked = null
        assertEquals(setOf("pkg.blocked"), refreshed(monitor).blockedPackages)
        assertEquals(1, store.writes.size)
    }

    @Test
    fun meld_missing_or_denied_clears_the_set_and_the_store() = runTest {
        val store = FakeBlockedStore(stored = setOf("pkg.blocked"))
        val monitor = monitor(store)
        meld.canRead = false
        assertEquals(emptySet<String>(), refreshed(monitor).blockedPackages)
        assertEquals(emptySet<String>(), store.stored)
    }

    @Test
    fun an_empty_blocked_read_clears_the_store() = runTest {
        val store = FakeBlockedStore(stored = setOf("pkg.blocked"))
        meld.blocked = emptyList()
        assertEquals(emptySet<String>(), refreshed(monitor(store)).blockedPackages)
        assertEquals(emptySet<String>(), store.stored)
    }

    @Test
    fun the_stored_set_is_published_before_the_provider_is_asked() = runTest {
        val store = FakeBlockedStore(stored = setOf("pkg.blocked"))
        val monitor = monitor(store)
        meld.blocked = null
        meld.onBlocked = { assertEquals(setOf("pkg.blocked"), monitor.state.value.blockedPackages) }
        monitor.refresh()
        advanceUntilIdle()
        assertEquals(setOf("pkg.blocked"), monitor.state.value.blockedPackages)
    }

    // The write is the slow part with a real store, so a refresh must not wait on it to publish the rest.
    @Test
    fun a_slow_write_does_not_hold_back_the_rest_of_the_refresh() = runTest {
        val release = CompletableDeferred<Unit>()
        val store = object : BlockedPackagesStore {
            override suspend fun read(): Set<String>? = null
            override suspend fun write(packages: Set<String>) {
                release.await()
            }
        }
        meld.blocked = listOf("pkg.blocked")
        meld.active = listOf("Work")
        bluetooth.connected = setOf(a)
        val monitor = monitor(store)

        monitor.refresh()
        advanceUntilIdle()

        // The write is still waiting, yet the whole state is already there.
        val state = monitor.state.value
        assertEquals(setOf("pkg.blocked"), state.blockedPackages)
        assertEquals(setOf("Work"), state.activeModes)
        assertEquals(setOf(a), state.connectedBluetooth)

        release.complete(Unit)
        advanceUntilIdle()
    }

    @Test
    fun a_failed_restore_still_reaches_ready_and_retries_later() = runTest {
        val store = FakeBlockedStore(stored = setOf("pkg.blocked"))
        store.failRead = true
        val monitor = monitor(store)
        refreshed(monitor)
        assertNull(monitor.state.value.blockedPackages)
        assertTrue(monitor.restored.value) // startup is not bricked
        store.failRead = false
        assertEquals(setOf("pkg.blocked"), refreshed(monitor).blockedPackages)
    }
}
