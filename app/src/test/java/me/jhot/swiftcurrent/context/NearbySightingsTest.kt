package me.jhot.swiftcurrent.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NearbySightingsTest {
    private val minute = 60_000L
    private fun at(ssid: String, minutes: Long, level: Int = -60, bssid: String = "a4:2b:00:00:00:01") =
        Sighting(ssid, bssid, level, minutes * minute)

    private fun names(seen: List<Sighting>?) = seen?.map { it.ssid }

    @Test
    fun a_network_missing_from_a_scan_stays_for_ten_minutes() {
        val sightings = NearbySightings()
        sightings.update(listOf(at("Lodge", 0), at("Cafe", 0)), 0)

        assertEquals(listOf("Lodge", "Cafe"), names(sightings.update(listOf(at("Cafe", 3)), 3 * minute)))
        assertEquals(listOf("Lodge", "Cafe"), names(sightings.update(emptyList(), 10 * minute)))
        assertEquals(listOf("Cafe"), names(sightings.update(emptyList(), 11 * minute)))
    }

    @Test
    fun nothing_recent_is_unknown_rather_than_nothing_nearby() {
        val sightings = NearbySightings()
        assertNull(sightings.update(emptyList(), 0))
        // Cached results from long ago, as after a restart with Wi-Fi off.
        assertNull(sightings.update(listOf(at("Lodge", 0)), 11 * minute))
    }

    @Test
    fun strongest_first_and_an_older_cached_result_does_not_replace_a_newer_one() {
        val sightings = NearbySightings()
        sightings.update(listOf(at("Lodge", 5, level = -80), at("Cafe", 5, level = -40, bssid = "a4:2b:00:00:00:02")), 5 * minute)

        val seen = sightings.update(listOf(at("Lodge", 1, level = -30)), 6 * minute)!!

        assertEquals(listOf("Cafe", "Lodge"), names(seen))
        assertEquals(-80, seen.last().level)
    }
}
