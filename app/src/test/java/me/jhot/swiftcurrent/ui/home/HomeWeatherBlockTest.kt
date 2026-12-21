package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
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
import me.jhot.swiftcurrent.weather.HomeWind
import me.jhot.swiftcurrent.weather.TempUnit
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
        temp: Int = 72,
        wind: HomeWind? = HomeWind(8, WindUnit.MPH, toDegrees = 45.0),
        stale: Boolean = false,
    ) = HomeWeather(WeatherGlyph.CLEAR_DAY, temp, TempUnit.F, wind, stale)

    private data class Scene(val weather: HomeWeather?, val widthDp: Int = 411, val fontScale: Float = 1f, val clock: String = "7:20")

    private var scene by mutableStateOf(Scene(null))
    private var taps = 0
    private var holds = 0
    private var weatherTaps = 0
    private var weatherHolds = 0
    private var agendaTaps = 0

    private fun show(weather: HomeWeather?, widthDp: Int = 411, fontScale: Float = 1f, clock: String = "7:20") {
        scene = Scene(weather, widthDp, fontScale, clock)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scene.fontScale)) {
                Box(Modifier.width(scene.widthDp.dp)) {
                    HomeScreen(
                        HomeUiState(clock = scene.clock, date = "Sun, Nov 8", nextEvent = null, favorites = emptyList(), anyStored = false, weather = scene.weather),
                        onClock = { taps++ }, onAgenda = { agendaTaps++ }, onItem = {}, onClockHold = { holds++ }, onWeather = { weatherTaps++ }, onWeatherHold = { weatherHolds++ },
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
    fun the_wind_sits_under_the_temperature() {
        show(weather())
        compose.onNodeWithTag("home-weather").assertExists()
        compose.onNodeWithText("72°", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("8 mph ↗", useUnmergedTree = true).assertExists()
        val temp = compose.onNodeWithText("72°", useUnmergedTree = true).getBoundsInRoot()
        val wind = compose.onNodeWithTag("home-weather-wind", useUnmergedTree = true).getBoundsInRoot()
        assert(wind.top >= temp.bottom) { "the wind is under the temperature" }
    }

    @Test
    fun calm_wind_still_shows() {
        show(weather(wind = HomeWind(0, WindUnit.MPH, toDegrees = null)))
        compose.onNodeWithText("0 mph", useUnmergedTree = true).assertExists()
    }

    @Test
    fun with_no_wind_direction_the_wind_is_just_the_speed() {
        show(weather(wind = HomeWind(32, WindUnit.KMH, toDegrees = null)))
        compose.onNodeWithText("32 km/h", useUnmergedTree = true).assertExists()
    }

    @Test
    fun with_no_wind_only_the_temperature_shows_and_never_the_word_null() {
        show(weather(wind = null))
        compose.onNodeWithText("72°", useUnmergedTree = true).assertExists()
        assertEquals(0, tagCount("home-weather-wind"))
        assertEquals(0, compose.onAllNodesWithText("null", substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes().size)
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
        recompose(weather())
        compose.onNodeWithTag("home-weather").assertExists()
        assert(compose.onNodeWithTag("home-weather").getBoundsInRoot().left >= without.right) { "the readout sits right of the clock" }
        assertEquals(without, compose.onNodeWithTag("clock").getBoundsInRoot())
        assertEquals(withoutDate, compose.onNodeWithTag("date").getBoundsInRoot())
    }

    @Test
    fun the_readout_is_the_same_height_with_and_without_wind() {
        show(weather())
        val with = compose.onNodeWithTag("home-weather").getBoundsInRoot().height
        recompose(weather(wind = null))
        val without = compose.onNodeWithTag("home-weather").getBoundsInRoot().height
        assertEquals(with, without)
    }

    @Test
    fun the_spoken_description_covers_only_what_is_drawn() {
        show(weather())
        compose.onNodeWithTag("home-weather").assert(
            androidx.compose.ui.test.SemanticsMatcher("speaks the wind") {
                it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString().contains("8 mph")
            },
        )
        recompose(weather(), widthDp = 340, clock = "10:42")
        compose.onNodeWithTag("home-weather").assert(
            androidx.compose.ui.test.SemanticsMatcher("does not speak a dropped wind") {
                !it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString().contains("mph")
            },
        )
    }

    @Test
    fun at_double_font_scale_on_a_narrow_screen_the_wind_goes_and_the_clock_stays_whole() {
        show(null, widthDp = 320, fontScale = 2f, clock = "10:42")
        val alone = compose.onNodeWithTag("clock").getBoundsInRoot()
        recompose(weather(), widthDp = 320, fontScale = 2f, clock = "10:42")
        assertEquals(alone, compose.onNodeWithTag("clock").getBoundsInRoot())
        assertEquals(0, tagCount("home-weather-wind"))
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

    @Test
    fun holding_the_readout_calls_onWeatherHold_and_does_not_open_the_forecast() {
        show(weather())
        compose.onNodeWithTag("home-weather").performTouchInput { longClick() }
        assertEquals(1, weatherHolds)
        assertEquals(0, weatherTaps)
        assertEquals(0, holds)
    }

    private fun blockBounds() = compose.onNodeWithTag("home-weather").getBoundsInRoot()

    @Test
    fun the_glyph_takes_the_room_the_text_leaves_between_32_and_48_dp() {
        var between = 0
        for ((index, width) in (340..440 step 4).withIndex()) {
            if (index == 0) show(weather(), widthDp = width, clock = "10:42") else recompose(weather(), widthDp = width)
            if (tagCount("home-weather-wind") == 0) continue
            val block = blockBounds().width
            val wind = compose.onNodeWithTag("home-weather-wind", useUnmergedTree = true).getBoundsInRoot().width
            val glyph = compose.onNodeWithTag("home-weather-glyph", useUnmergedTree = true).getBoundsInRoot().width
            val expected = minOf(48.dp, block - 8.dp - wind)
            assert(glyph >= 31.5.dp && glyph > expected - 1.dp && glyph < expected + 0.5.dp) { "$width: glyph $glyph, room $expected" }
            if (glyph > 33.dp && glyph < 47.dp) between++
        }
        assert(between > 0) { "no width gave an in-between size" }
    }

    @Test
    fun tapping_the_readout_calls_onClick() {
        show(weather())
        val node = compose.onNodeWithTag("home-weather")
        node.performClick()
        assertEquals(1, weatherTaps)
        val config = node.fetchSemanticsNode().config
        assertEquals(Role.Button, config.getOrNull(SemanticsProperties.Role))
        assertEquals("Opens the forecast", config.getOrNull(SemanticsActions.OnClick)?.label)
    }

    @Test
    fun the_tap_target_fills_the_block_and_is_at_least_two_lines_tall() {
        // 1x, a small font scale (the block must not shrink under the 48 dp touch target), and a narrow screen at 2x
        // where the glyph and wind are gone.
        for ((index, case) in listOf(411 to 1f, 360 to 1f, 411 to 0.85f, 400 to 2f).withIndex()) {
            val (width, scale) = case
            weatherTaps = 0
            if (index == 0) show(weather()) else recompose(weather(), widthDp = width, fontScale = scale)
            val bounds = blockBounds()
            val clock = compose.onNodeWithTag("clock").getBoundsInRoot()
            assert(bounds.height >= 48.dp) { "$width/$scale: ${bounds.height}" }
            assert(bounds.width > 0.dp && bounds.left >= clock.right) { "$width/$scale: $bounds" }
            // The right edge, away from the text.
            compose.onNodeWithTag("home-weather").performTouchInput { click(Offset(this.width - 2f, 2f)) }
            assertEquals("$width/$scale", 1, weatherTaps)
        }
    }

    @Test
    fun a_block_that_draws_nothing_is_not_tappable() {
        // Wide enough for the clock but not for the temperature beside it.
        show(weather(), widthDp = 320, fontScale = 2f, clock = "12:59")
        assertEquals(0, tagCount("home-weather"))
        assertEquals(0, weatherTaps)
    }

    @Test
    fun tapping_the_weather_calls_onWeather_and_not_onAgenda_or_onClock() {
        show(weather())
        compose.onNodeWithTag("home-weather").performClick()
        assertEquals(1, weatherTaps)
        assertEquals(0, agendaTaps)
        assertEquals(0, taps)
    }

    @Test
    fun tapping_the_clock_and_date_still_work_with_weather_showing() {
        show(weather())
        compose.onNodeWithTag("clock").performClick()
        compose.onNodeWithTag("date").performClick()
        assertEquals(1, taps)
        assertEquals(1, agendaTaps)
        assertEquals(0, weatherTaps)
    }
}
