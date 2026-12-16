package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import me.jhot.swiftcurrent.weather.HomeWeather
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.WeatherNote
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class HomeWeatherBlockTest {
    @get:Rule
    val compose = createComposeRule()

    private fun weather(
        high: Int? = 72,
        low: Int? = 55,
        note: WeatherNote? = null,
        stale: Boolean = false,
    ) = HomeWeather(WeatherGlyph.CLEAR_DAY, high, low, TempUnit.F, note, stale)

    private val rain = WeatherNote.Precip(60, snow = false)

    private data class Scene(val weather: HomeWeather?, val widthDp: Int = 411, val fontScale: Float = 1f, val clock: String = "7:20")

    private var scene by mutableStateOf(Scene(null))
    private var taps = 0
    private var holds = 0

    private fun show(weather: HomeWeather?, widthDp: Int = 411, fontScale: Float = 1f, clock: String = "7:20") {
        scene = Scene(weather, widthDp, fontScale, clock)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scene.fontScale)) {
                Box(Modifier.width(scene.widthDp.dp)) {
                    HomeScreen(
                        HomeUiState(clock = scene.clock, date = "Sun, Nov 8", nextEvent = null, favorites = emptyList(), anyStored = false, weather = scene.weather),
                        onClock = { taps++ }, onAgenda = {}, onItem = {}, onClockHold = { holds++ },
                        insets = WindowInsets(top = 0.dp, bottom = 0.dp),
                    )
                }
            }
        }
    }

    private fun recompose(weather: HomeWeather?, widthDp: Int = scene.widthDp, fontScale: Float = scene.fontScale, clock: String = scene.clock) {
        compose.runOnUiThread { scene = Scene(weather, widthDp, fontScale, clock) }
        compose.waitForIdle()
    }

    private fun tagCount(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun with_a_note_the_temperatures_share_the_top_line_and_the_note_sits_under_them() {
        show(weather(note = rain))
        compose.onNodeWithTag("home-weather").assertExists()
        compose.onNodeWithTag("home-weather-note", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("60% rain", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("72°", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("55°", useUnmergedTree = true).assertExists()
        val note = compose.onNodeWithTag("home-weather-note", useUnmergedTree = true).getBoundsInRoot()
        val high = compose.onNodeWithText("72°", useUnmergedTree = true).getBoundsInRoot()
        val low = compose.onNodeWithText("55°", useUnmergedTree = true).getBoundsInRoot()
        assertEquals("high and low are on one line", high.top, low.top)
        assert(note.top >= high.bottom) { "the note is under the temperatures" }
    }

    @Test
    fun without_a_note_the_high_sits_over_the_low() {
        show(weather())
        assertEquals(0, tagCount("home-weather-note"))
        val high = compose.onNodeWithText("72°", useUnmergedTree = true).getBoundsInRoot()
        val low = compose.onNodeWithText("55°", useUnmergedTree = true).getBoundsInRoot()
        assert(low.top >= high.bottom) { "the low is under the high" }
    }

    @Test
    fun no_weather_draws_nothing() {
        show(null)
        assertEquals(0, tagCount("home-weather"))
    }

    @Test
    fun the_clock_does_not_move_when_weather_appears() {
        show(null)
        val without = compose.onNodeWithTag("clock").getBoundsInRoot()
        val withoutDate = compose.onNodeWithTag("date").getBoundsInRoot()
        recompose(weather(note = rain))
        compose.onNodeWithTag("home-weather").assertExists()
        assert(compose.onNodeWithTag("home-weather").getBoundsInRoot().left >= without.right) { "the readout sits right of the clock" }
        assertEquals(without, compose.onNodeWithTag("clock").getBoundsInRoot())
        assertEquals(withoutDate, compose.onNodeWithTag("date").getBoundsInRoot())
    }

    @Test
    fun the_readout_is_the_same_height_with_and_without_a_note() {
        show(weather(note = rain))
        val withNote = compose.onNodeWithTag("home-weather").getBoundsInRoot().height
        recompose(weather())
        val without = compose.onNodeWithTag("home-weather").getBoundsInRoot().height
        assertEquals(withNote, without)
    }

    @Test
    fun a_missing_high_or_low_shows_one_temperature_and_never_the_word_null() {
        show(weather(high = null, note = rain))
        assertEquals(0, compose.onAllNodesWithText("null", substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("55°", useUnmergedTree = true).assertExists()
        assertEquals(0, compose.onAllNodesWithText("72°", useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("60% rain", useUnmergedTree = true).assertExists()
        recompose(weather(low = null))
        compose.onNodeWithText("72°", useUnmergedTree = true).assertExists()
        assertEquals(0, compose.onAllNodesWithText("55°", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("null", substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, tagCount("home-weather-note"))
    }

    @Test
    fun with_neither_temperature_only_the_glyph_remains_and_the_note_is_dropped() {
        show(weather(high = null, low = null, note = rain))
        compose.onNodeWithTag("home-weather").assertExists()
        assertEquals(0, tagCount("home-weather-note"))
        assertEquals(0, compose.onAllNodesWithText("60% rain", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("null", substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        // The block is the glyph alone: it has width and height but no text in it.
        val bounds = compose.onNodeWithTag("home-weather").getBoundsInRoot()
        assert(bounds.width > 0.dp && bounds.height > 0.dp)
    }

    @Test
    fun the_spoken_description_covers_only_what_is_drawn() {
        show(weather(note = rain))
        compose.onNodeWithTag("home-weather").assert(
            androidx.compose.ui.test.SemanticsMatcher("speaks the note") {
                it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString().contains("60% rain")
            },
        )
        recompose(weather(high = null, low = null, note = rain))
        compose.onNodeWithTag("home-weather").assert(
            androidx.compose.ui.test.SemanticsMatcher("does not speak a dropped note") {
                !it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString().contains("rain")
            },
        )
    }

    @Test
    fun a_wind_note_has_the_number_first_and_the_arrow_last() {
        show(weather(note = WeatherNote.Wind(20, WindUnit.MPH, toDegrees = 45.0)))
        compose.onNodeWithText("20 mph ↗", useUnmergedTree = true).assertExists()
    }

    @Test
    fun with_no_wind_direction_the_note_is_just_the_speed() {
        show(weather(note = WeatherNote.Wind(32, WindUnit.KMH, toDegrees = null)))
        compose.onNodeWithText("32 km/h", useUnmergedTree = true).assertExists()
    }

    @Test
    fun a_snow_note_says_snow() {
        show(weather(note = WeatherNote.Precip(70, snow = true)))
        compose.onNodeWithText("70% snow", useUnmergedTree = true).assertExists()
    }

    @Test
    fun at_double_font_scale_on_a_narrow_screen_the_note_goes_and_the_clock_stays_whole() {
        show(null, widthDp = 320, fontScale = 2f, clock = "10:42")
        val alone = compose.onNodeWithTag("clock").getBoundsInRoot()
        recompose(weather(note = rain), widthDp = 320, fontScale = 2f, clock = "10:42")
        assertEquals(alone, compose.onNodeWithTag("clock").getBoundsInRoot())
        assertEquals(0, tagCount("home-weather-note"))
        assert(compose.onNodeWithTag("clock").getBoundsInRoot().right <= 320.dp) { "the clock is not clipped" }
    }

    @Test
    fun the_clock_still_opens_alarms_on_a_tap_and_the_clock_app_on_a_long_press() {
        show(weather())
        compose.onNodeWithTag("clock").performClick()
        compose.onNodeWithTag("clock").performTouchInput { longClick() }
        assertEquals(1, taps)
        assertEquals(1, holds)
    }
}
