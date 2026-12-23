package me.jhot.swiftcurrent.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextStateTest {
    private val home = WifiState.Connected("Home", "a4:2b:00:00:00:1f", 7)

    private fun merged(read: WifiState?, previous: WifiState? = home) =
        ContextState(wifi = read).keepingLastKnown(ContextState(wifi = previous)).wifi

    @Test
    fun hidden_read_on_same_network_keeps_the_name() = assertEquals(home, merged(WifiState.Hidden(7)))

    @Test
    fun hidden_read_on_another_network_replaces_it() = assertEquals(WifiState.Hidden(8), merged(WifiState.Hidden(8)))

    @Test
    fun partly_hidden_read_on_same_network_keeps_the_bssid() =
        assertEquals(home, merged(WifiState.Connected("Home", null, 7)))

    @Test
    fun partly_hidden_read_elsewhere_does_not_borrow_a_bssid() {
        val otherNetwork = WifiState.Connected("Home", null, 8)
        val otherName = WifiState.Connected("Cafe", null, 7)
        assertEquals(otherNetwork, merged(otherNetwork))
        assertEquals(otherName, merged(otherName))
    }

    @Test
    fun off_replaces_connected() = assertEquals(WifiState.Off, merged(WifiState.Off))

    @Test
    fun null_read_keeps_previous() = assertEquals(home, merged(null))

    @Test
    fun an_unknown_nearby_list_never_falls_back_to_an_older_one() {
        val old = ContextState(nearby = listOf(AccessPoint("Lodge", "a4:2b:00:00:00:01")))
        assertEquals(null, ContextState().keepingLastKnown(old).nearby)
    }
}
