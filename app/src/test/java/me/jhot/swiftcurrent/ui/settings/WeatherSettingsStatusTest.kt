package me.jhot.swiftcurrent.ui.settings

import me.jhot.swiftcurrent.weather.WeatherState
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherSettingsStatusTest {
    private fun status(
        enabled: Boolean = true,
        granted: Boolean = true,
        askedAndDenied: Boolean = false,
        canAskAgain: Boolean = true,
        state: WeatherState? = null,
    ) = weatherStatus(enabled, granted, askedAndDenied, canAskAgain, state)

    @Test
    fun a_switch_that_is_off_says_nothing_whatever_else_is_true() {
        assertEquals(WeatherStatus.Ok, status(enabled = false, granted = false, askedAndDenied = true, canAskAgain = false, state = WeatherState.OutOfCoverage))
    }

    @Test
    fun on_with_the_permission_is_fine() {
        assertEquals(WeatherStatus.Ok, status())
        assertEquals(WeatherStatus.Ok, status(state = WeatherState.Unavailable))
    }

    @Test
    fun on_without_the_permission_reads_as_denied_even_before_the_owner_was_asked() {
        // A restored backup: enabled and never asked here.
        assertEquals(WeatherStatus.PermissionDenied, status(granted = false))
        assertEquals(WeatherStatus.PermissionDenied, status(granted = false, askedAndDenied = true, canAskAgain = true))
    }

    @Test
    fun denied_for_good_only_after_a_denial_with_no_dialog_left() {
        assertEquals(WeatherStatus.PermissionBlocked, status(granted = false, askedAndDenied = true, canAskAgain = false))
        assertEquals(WeatherStatus.PermissionDenied, status(granted = false, askedAndDenied = false, canAskAgain = false))
    }

    @Test
    fun outside_coverage_is_reported_only_while_the_permission_is_held() {
        assertEquals(WeatherStatus.OutOfCoverage, status(state = WeatherState.OutOfCoverage))
        assertEquals(WeatherStatus.PermissionDenied, status(granted = false, state = WeatherState.OutOfCoverage))
    }
}
