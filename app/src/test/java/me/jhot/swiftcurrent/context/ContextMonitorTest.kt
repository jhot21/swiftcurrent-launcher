package me.jhot.swiftcurrent.context

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.jhot.swiftcurrent.core.AccessPoint
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.WifiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ContextMonitorTest {
    private val a = "AA:BB:CC:DD:EE:01"
    private val b = "AA:BB:CC:DD:EE:02"

    private class FakeMeld : MeldModes {
        @Volatile var modes: List<String>? = null

        @Volatile var active: List<String>? = null

        @Volatile var fails = false
        val activeReads = java.util.concurrent.atomic.AtomicInteger()
        override fun modes(): List<String>? = if (fails) throw SecurityException("denied") else modes
        override fun active(): List<String>? {
            activeReads.incrementAndGet()
            return if (fails) throw SecurityException("denied") else active
        }
    }

    private class FakeBluetooth : BluetoothDevices {
        @Volatile var paired: List<PairedDevice>? = null

        @Volatile var connected: Set<String>? = null

        @Volatile var fails = false
        override fun paired(): List<PairedDevice>? = if (fails) throw IllegalStateException("binder died") else paired
        override fun connected(): Set<String>? = if (fails) throw IllegalStateException("binder died") else connected
    }

    private class FakeWifi : WifiNetworks {
        @Volatile var state: WifiState? = null

        @Volatile var fails = false
        override fun current(): WifiState? = if (fails) throw SecurityException("denied") else state

        @Volatile var scan: List<Sighting>? = null

        @Volatile var visible = true
        override fun onScreen() = visible
        override fun scan(): List<Sighting>? = if (fails) throw SecurityException("denied") else scan
        override fun problem(): WifiProblem? = null
        override fun watch(onChange: () -> Unit, onScan: () -> Unit) = Unit
    }

    private class FakeSeen : SeenNetworks {
        val recorded = java.util.concurrent.CopyOnWriteArrayList<String>()

        @Volatile var fails = false
        override fun names(): List<String> = recorded.toList()
        override fun record(name: String) {
            if (fails) throw IllegalStateException("disk full")
            recorded += name
        }
        override fun forget(name: String) = Unit
    }

    private val seen = FakeSeen()
    private val wifi = FakeWifi()
    private val meld = FakeMeld()
    private var now = 0L
    private var nearbyUsed = true
    private val bluetooth = FakeBluetooth()

    private fun TestScope.monitor() =
        ContextMonitor(meld, bluetooth, StandardTestDispatcher(testScheduler), this, wifi, seen, now = { testScheduler.currentTime + now }, usesNearby = { nearbyUsed })

    private fun TestScope.refreshed(monitor: ContextMonitor): ContextState {
        monitor.refresh()
        runCurrent()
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
    fun refresh_publishes_wifi_and_a_failing_wifi_read_stops_nothing_else() = runTest {
        val monitor = monitor()
        wifi.state = WifiState.Connected("Home", null, 7)
        assertEquals(wifi.state, refreshed(monitor).wifi)

        wifi.fails = true
        bluetooth.connected = setOf(a)
        val after = refreshed(monitor)
        assertEquals(WifiState.Connected("Home", null, 7), after.wifi)
        assertEquals(setOf(a), after.connectedBluetooth)
    }

    @Test
    fun only_a_name_that_was_read_is_remembered() = runTest {
        val monitor = monitor()
        wifi.state = WifiState.Connected("Home", null, 7)
        refreshed(monitor)
        // Hidden on the same network keeps the name in the state, but nothing new was read.
        wifi.state = WifiState.Hidden(7)
        refreshed(monitor)
        wifi.state = WifiState.Off
        refreshed(monitor)

        assertEquals(listOf("Home"), seen.recorded.toList())
    }

    @Test
    fun a_failing_store_does_not_stop_the_refresh() = runTest {
        seen.fails = true
        wifi.state = WifiState.Connected("Home", null, 7)

        assertEquals(wifi.state, refreshed(monitor()).wifi)
    }

    @Test
    fun nearby_outlasts_one_missed_scan_and_a_failed_read_is_unknown() = runTest {
        val monitor = monitor()
        wifi.scan = listOf(Sighting("Lodge", "a4:2b:00:00:00:01", -60, 0))
        assertEquals(listOf(AccessPoint("Lodge", "a4:2b:00:00:00:01")), refreshed(monitor).nearby)

        now = 60_000
        wifi.scan = emptyList()
        assertEquals(listOf(AccessPoint("Lodge", "a4:2b:00:00:00:01")), refreshed(monitor).nearby)

        wifi.scan = null
        assertNull(refreshed(monitor).nearby)
        // Joining nothing: a scanned name is not remembered as joined.
        assertEquals(emptyList<String>(), seen.recorded.toList())
    }

    @Test
    fun an_off_screen_read_neither_looks_nor_expires_what_was_seen() = runTest {
        val monitor = monitor()
        wifi.scan = listOf(Sighting("Lodge", "a4:2b:00:00:00:01", -60, 0))
        val known = refreshed(monitor).nearby

        // Android gives an app that is off screen an empty list, which says nothing.
        wifi.visible = false
        wifi.scan = emptyList()
        now = 11 * 60_000
        assertEquals(known, refreshed(monitor).nearby)

        wifi.visible = true
        assertNull(refreshed(monitor).nearby)
    }

    @Test
    fun a_scan_is_read_only_on_screen_and_when_a_favorite_uses_nearby() = runTest {
        val monitor = monitor()
        meld.active = emptyList()
        suspend fun scanned(visible: Boolean, used: Boolean): Int {
            wifi.visible = visible
            nearbyUsed = used
            monitor.onScan()
            runCurrent()
            return meld.activeReads.get()
        }

        assertEquals(0, scanned(visible = false, used = true))
        assertEquals(0, scanned(visible = true, used = false))
        assertEquals(1, scanned(visible = true, used = true))
    }

    @Test
    fun what_was_seen_expires_without_waiting_for_an_event() = runTest {
        val monitor = monitor()
        wifi.scan = listOf(Sighting("Lodge", "a4:2b:00:00:00:01", -60, 0))
        refreshed(monitor)
        wifi.scan = emptyList()

        advanceTimeBy(9 * 60_000L)
        assertEquals(1, monitor.state.value.nearby?.size)
        advanceTimeBy(2 * 60_000L)
        assertNull(monitor.state.value.nearby)
    }
}
