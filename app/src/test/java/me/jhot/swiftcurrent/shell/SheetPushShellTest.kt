package me.jhot.swiftcurrent.shell

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import me.jhot.swiftcurrent.WatchdogTimeout
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Settings
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.weather.Condition
import me.jhot.swiftcurrent.weather.Current
import me.jhot.swiftcurrent.weather.Day
import me.jhot.swiftcurrent.weather.Forecast
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.Period
import me.jhot.swiftcurrent.weather.Weather
import me.jhot.swiftcurrent.weather.WeatherState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule as JUnitRule

/** A forecast long enough that its sheet is as tall as it is allowed to be. */
private class LongWeather(private val nowMs: Long) : Weather {
    private val now = Instant.ofEpochMilli(nowMs)

    override suspend fun refreshIfStale(): WeatherState = WeatherState.Showing(
        forecast = Forecast(
            current = Current(Condition.CLEAR_DAY, 20.0, null),
            days = listOf(Day(LocalDate.now(ZoneId.of("UTC")), 20.0, 10.0, Condition.CLEAR_DAY, null, null)),
            zone = ZoneId.of("UTC"),
            fetchedAt = now,
            periods = (0 until 14).map {
                Period(
                    start = now.plusSeconds(it * 43_200L), end = now.plusSeconds((it + 1) * 43_200L),
                    isDaytime = it % 2 == 0, temperatureC = 20.0, condition = Condition.CLEAR_DAY, text = "Sunny.",
                    precipChancePercent = null, windKmh = null, windFromDegrees = null,
                )
            },
        ),
        stale = false,
    )

    override suspend fun series(forecast: Forecast): ForecastSeries? = null
}

private class PushDeps(val base: FakeDependencies, override val weather: Weather) : LauncherDependencies by base

/** Home's clock row under the shell's sheets. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class SheetPushShellTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:JUnitRule
    val timeout = WatchdogTimeout(seconds = 120)

    private lateinit var state: ShellState

    private fun entry(id: String, popup: Popup? = null) =
        Entry(id, Target.App("pkg.$id/.Main"), customLabel = "Item $id", popup = popup)

    private val folder = entry("folder", Popup((1..40).map { PopupRow.Item(entry("p$it")) }))
    private val small = entry("small", Popup(listOf(PopupRow.Item(entry("only")))))

    private fun show() {
        val data = LauncherData(favorites = listOf(folder, small) + (1..5).map { entry("f$it") }, settings = Settings(weatherEnabled = true))
        val base = FakeDependencies(data, emptyList())
        base.grantedPermissions += Manifest.permission.ACCESS_COARSE_LOCATION
        val deps = PushDeps(base, LongWeather(base.clock.nowMs()))
        state = ShellState()
        val model = ShellData(deps, Dispatchers.IO)
        compose.setContent { LauncherShell(deps, state = state, model = model, permissions = FakePermissions().factory) }
        waitFor("home-weather")
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String) = compose.waitUntil(5_000) { exists(tag) }
    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

    private fun open(tag: String, action: () -> Unit) {
        compose.runOnUiThread { action() }
        waitFor(tag)
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun assertPushedClearOf(sheetTag: String, rest: Float) {
        val clock = bounds("clock")
        assertTrue("the clock moved up: rest=$rest now=${clock.top}", clock.top.value < rest - 1f)
        assertTrue("clock bottom ${clock.bottom} clears the sheet ${bounds(sheetTag).top}", clock.bottom.value <= bounds(sheetTag).top.value + 1f)
    }

    @Test fun the_weather_sheet_pushes_the_clock_but_not_the_date() {
        show()
        val rest = bounds("clock").top.value
        val date = bounds("date").top.value
        open("weather-sheet") { state.openWeather() }
        assertPushedClearOf("sheet-surface", rest)
        assertEquals(date, bounds("date").top.value, 0.5f)
        back()
        assertEquals(rest, bounds("clock").top.value, 0.5f)
    }

    @Test fun a_tall_folder_pushes_the_clock() {
        show()
        val rest = bounds("clock").top.value
        open("popup-sheet") { state.openPopup(folder, null) }
        assertPushedClearOf("popup-sheet", rest)
    }

    @Test fun the_clock_follows_a_held_drag() {
        show()
        val rest = bounds("clock").top.value
        open("weather-sheet") { state.openWeather() }
        val pushed = bounds("clock").top.value
        val sheet = bounds("sheet-surface").top.value
        assertTrue("pushed before the drag: rest=$rest now=$pushed", pushed < rest - 1f)
        val handle = compose.onNodeWithTag("sheet-handle", useUnmergedTree = true)
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, 150f), delayMillis = 1_000)
        }
        compose.waitForIdle()
        val moved = bounds("sheet-surface").top.value - sheet
        assertTrue("sheet moved: $moved", moved > 10f)
        assertEquals(minOf(rest, pushed + moved), bounds("clock").top.value, 1f)
        handle.performTouchInput { advanceEventTime(500); up() }
    }

    @Test fun closing_the_upper_of_two_popups_settles_to_the_lower() {
        show()
        val rest = bounds("clock").top.value
        open("popup-sheet") { state.openPopup(small, null) }
        val underSmall = bounds("clock").top.value
        compose.runOnUiThread { state.openPopup(folder, null) }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("popup-sheet", useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
        compose.waitForIdle()
        assertTrue("the taller one pushes further", bounds("clock").top.value < minOf(underSmall, rest) - 1f)
        back()
        assertEquals(underSmall, bounds("clock").top.value, 0.5f)
    }

    @Config(qualifiers = "w411dp-h460dp-xxhdpi")
    @Test
    fun a_short_screen_leaves_the_clock_alone() {
        show()
        val rest = bounds("clock").top.value
        open("weather-sheet") { state.openWeather() }
        assertEquals(rest, bounds("clock").top.value, 0.5f)
        back()
        open("popup-sheet") { state.openPopup(folder, null) }
        assertEquals(rest, bounds("clock").top.value, 0.5f)
    }
}
