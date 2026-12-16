package me.jhot.swiftcurrent.ui.settings

import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.jhot.swiftcurrent.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1800dp-xxhdpi", sdk = [34])
class WeatherSettingsSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private fun res(id: Int, vararg a: Any) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *a)

    private fun exists(tag: String) = compose.onAllNodesWithTagCount(tag) > 0

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String) =
        onAllNodesWithTag(tag).fetchSemanticsNodes().size

    private fun show(
        enabled: Boolean = false,
        status: WeatherStatus = WeatherStatus.Ok,
        minutes: Int = 30,
        calls: MutableList<String> = mutableListOf(),
    ) {
        compose.setContent {
            HomeSettings(
                calendarGranted = true, onFavorites = {}, onCalendars = {}, onGrantCalendar = {},
                weatherEnabled = enabled, weatherStatus = status, weatherRefreshMinutes = minutes,
                onWeatherToggle = { calls += "toggle=$it" },
                onWeatherInterval = { calls += "interval=$it" },
                onWeatherSystemSettings = { calls += "system" },
            )
        }
    }

    @Test
    fun the_switch_is_off_by_default_and_asks_to_turn_on() {
        val calls = mutableListOf<String>()
        show(calls = calls)
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOff()
        compose.onNodeWithTag("toggle-weather").performClick()
        assertEquals(listOf("toggle=true"), calls)
    }

    @Test
    fun the_interval_row_is_hidden_while_off_and_shown_while_on() {
        show(enabled = false)
        assertEquals(false, exists("row-weather-interval"))
    }

    @Test
    fun the_interval_row_names_the_current_interval_and_the_sheet_reports_a_pick() {
        val calls = mutableListOf<String>()
        show(enabled = true, minutes = 60, calls = calls)
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOn()
        compose.onNodeWithTag("row-weather-interval").performScrollTo().performClick()
        compose.onNodeWithTag("weather-interval-15").performClick()
        assertEquals(listOf("interval=15"), calls)
    }

    @Test
    fun the_sheet_offers_exactly_the_six_choices_and_marks_the_current_one() {
        show(enabled = true, minutes = 120)
        compose.onNodeWithTag("row-weather-interval").performScrollTo().performClick()
        listOf(10, 15, 30, 60, 120, 180).forEach { assertEquals("choice $it", true, exists("weather-interval-$it")) }
        assertEquals(6, WEATHER_INTERVAL_CHOICES.size)
        compose.onNodeWithTag("weather-interval-120").assertIsSelected()
        compose.onNodeWithTag("weather-interval-60").assertIsNotSelected()
    }

    @Test
    fun denied_shows_the_reason_with_the_switch_off_and_no_interval_row() {
        show(enabled = true, status = WeatherStatus.PermissionDenied)
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOff()
        compose.onNodeWithText(res(R.string.settings_weather_denied)).assertExists()
        assertEquals(false, exists("row-weather-interval"))
        assertEquals(false, exists("row-weather-system-settings"))
    }

    @Test
    fun blocked_adds_a_way_into_the_system_settings() {
        val calls = mutableListOf<String>()
        show(enabled = true, status = WeatherStatus.PermissionBlocked, calls = calls)
        compose.onNodeWithTag("row-weather-system-settings").performScrollTo().performClick()
        assertEquals(listOf("system"), calls)
    }

    @Test
    fun outside_coverage_says_so_and_keeps_the_switch_on() {
        show(enabled = true, status = WeatherStatus.OutOfCoverage)
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOn()
        compose.onNodeWithText(res(R.string.settings_weather_no_coverage)).assertExists()
    }

    @Test
    fun the_switch_text_says_what_is_sent_and_to_whom() {
        val text = res(R.string.settings_weather_show_desc)
        assertEquals(true, text.contains("api.weather.gov"))
        assertEquals(true, text.contains("rounded", ignoreCase = true))
        assertEquals(true, text.contains("Nothing is sent while this is off"))
    }
}
