package me.jhot.swiftcurrent.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiPickerOrderTest {
    private val seen = listOf("Home", "Office", "Cafe", "Gym")
    private val nearby = listOf("Lodge", "Cafe", "Shuttle", "Office")

    @Test
    fun connected_puts_joined_and_nearby_first_and_strangers_last() {
        assertEquals(
            listOf("Office", "Cafe", "Home", "Gym", "Lodge", "Shuttle"),
            pickerNames(current = null, seen, nearby, nearbyMode = false),
        )
    }

    @Test
    fun nearby_puts_every_nearby_name_before_the_rest() {
        assertEquals(
            listOf("Office", "Cafe", "Lodge", "Shuttle", "Home", "Gym"),
            pickerNames(current = null, seen, nearby, nearbyMode = true),
        )
    }

    @Test
    fun the_current_network_has_its_own_row() {
        assertEquals(listOf("Lodge"), pickerNames("Home", listOf("Home"), listOf("Home", "Lodge"), nearbyMode = true))
    }
}
