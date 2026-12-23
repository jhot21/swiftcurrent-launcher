package me.jhot.swiftcurrent.context

import me.jhot.swiftcurrent.core.WifiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiNetworksTest {
    private fun ssidOf(raw: String?) = wifiState(7, raw, null)

    @Test
    fun no_network_is_off() = assertEquals(WifiState.Off, wifiState(null, "\"Home\"", null))

    @Test
    fun only_the_outer_quotes_are_stripped() {
        assertEquals(WifiState.Connected("Home", null, 7), ssidOf("\"Home\""))
        assertEquals(WifiState.Connected("a \"b\" ☕", null, 7), ssidOf("\"a \"b\" ☕\""))
        // A name that is not valid UTF-8 comes as unquoted hex.
        assertEquals(WifiState.Connected("c0ffee", null, 7), ssidOf("c0ffee"))
    }

    @Test
    fun a_withheld_name_is_hidden() {
        for (raw in listOf("<unknown ssid>", "", "\"\"", null)) assertEquals(WifiState.Hidden(7), ssidOf(raw))
    }

    @Test
    fun access_point_is_lowercase_and_the_placeholder_is_none() {
        assertEquals(WifiState.Connected("H", "a4:2b:00:00:00:1f", 7), wifiState(7, "\"H\"", "A4:2B:00:00:00:1F"))
        assertEquals(WifiState.Connected("H", null, 7), wifiState(7, "\"H\"", "02:00:00:00:00:00"))
    }

    private fun wifi(handle: Long, vpn: Boolean = false) = NetworkFacts(handle, wifi = true, vpn = vpn)

    @Test
    fun a_vpn_over_wifi_is_skipped() = assertEquals(2L, pickWifi(listOf(wifi(1, vpn = true), wifi(2)), null, emptySet()))

    @Test
    fun a_lost_network_still_listed_is_ignored() = assertNull(pickWifi(listOf(wifi(1)), 1, setOf(1L)))

    @Test
    fun the_newest_of_two_wifi_networks_wins() {
        assertEquals(2L, pickWifi(listOf(wifi(1), wifi(2)), 2, emptySet()))
        assertEquals(1L, pickWifi(listOf(wifi(1), wifi(2)), 9, emptySet()))
    }

    @Test
    fun other_transports_are_not_wifi() = assertNull(pickWifi(listOf(NetworkFacts(1, wifi = false, vpn = false)), 1, emptySet()))

    @Test
    fun a_scan_result_without_a_name_or_address_is_skipped() {
        assertEquals(Sighting("Lodge", "a4:2b:00:00:00:1f", -60, 5), sighting("Lodge", "A4:2B:00:00:00:1F", -60, 5_000))
        assertEquals(null, sighting("", "a4:2b:00:00:00:1f", -60, 5_000))
        assertEquals(null, sighting("\u0000\u0000", "a4:2b:00:00:00:1f", -60, 5_000))
        assertEquals(null, sighting("Lodge", null, -60, 5_000))
        // Android's stand-in for a name it will not give: it would match any other such network.
        assertEquals(null, sighting("<unknown ssid>", "a4:2b:00:00:00:1f", -60, 5_000))
    }
}
