package me.jhot.swiftcurrent.shell

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.WatchdogTimeout
import me.jhot.swiftcurrent.core.Backup
import me.jhot.swiftcurrent.core.ImportResult
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Settings
import me.jhot.swiftcurrent.lock.Screen
import me.jhot.swiftcurrent.weather.Condition
import me.jhot.swiftcurrent.weather.Current
import me.jhot.swiftcurrent.weather.Day
import me.jhot.swiftcurrent.weather.Forecast
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.Period
import me.jhot.swiftcurrent.weather.Weather
import me.jhot.swiftcurrent.weather.WeatherState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule as JUnitRule

private const val LOCATION = Manifest.permission.ACCESS_COARSE_LOCATION

private val WEATHER_ZONE: ZoneId = ZoneId.of("UTC")

private fun weatherShowing(today: LocalDate = LocalDate.now(WEATHER_ZONE), periods: List<Period> = emptyList()) = WeatherState.Showing(
    forecast = Forecast(
        current = Current(Condition.CLEAR_DAY, 20.0, null),
        days = listOf(Day(today, 20.0, 10.0, Condition.CLEAR_DAY, null, null)),
        zone = WEATHER_ZONE,
        fetchedAt = Instant.parse("2026-12-15T12:00:00Z"),
        periods = periods,
    ),
    stale = false,
)

private fun period(nowMs: Long, startHour: Long, day: Boolean) = Period(
    start = Instant.ofEpochMilli(nowMs).plusSeconds(startHour * 3600),
    end = Instant.ofEpochMilli(nowMs).plusSeconds((startHour + 12) * 3600),
    isDaytime = day, temperatureC = 20.0, condition = Condition.CLEAR_DAY, text = "Sunny.",
    precipChancePercent = null, windKmh = null, windFromDegrees = null,
)

private fun seriesAt(nowMs: Long) = ForecastSeries(
    version = 1, fetchedAt = Instant.ofEpochMilli(nowMs), start = Instant.ofEpochMilli(nowMs),
    temperatureC = List(72) { 5.0 }, feelsLikeC = List(72) { null }, windKmh = List(72) { null },
    gustKmh = List(72) { null }, precipChancePercent = List(72) { null },
    skyCoverPercent = List(72) { null }, humidityPercent = List(72) { null },
)

private class FakeWeather(@Volatile var result: WeatherState, private val series: ForecastSeries? = null) : Weather {
    val calls = AtomicInteger()
    val seriesCalls = AtomicInteger()

    val forced = AtomicInteger()

    @Volatile var forcedResult: WeatherState? = null

    override suspend fun refreshIfStale(): WeatherState {
        calls.incrementAndGet()
        return result
    }

    override suspend fun refresh(): WeatherState {
        forced.incrementAndGet()
        return forcedResult ?: result
    }

    override suspend fun series(forecast: Forecast): ForecastSeries? {
        seriesCalls.incrementAndGet()
        return series
    }
}

private class DelayedWeather(private val result: WeatherState) : Weather {
    val calls = AtomicInteger()
    val started = CompletableDeferred<Unit>()
    val gate = CompletableDeferred<Unit>()
    val returns = AtomicInteger()

    override suspend fun refreshIfStale(): WeatherState {
        calls.incrementAndGet()
        started.complete(Unit)
        gate.await()
        returns.incrementAndGet()
        return result
    }

    override suspend fun series(forecast: Forecast): ForecastSeries? = null
}

private class WeatherDeps(val base: FakeDependencies, override val weather: Weather) : LauncherDependencies by base

/** Weather from the foreground effect through Home and the switch in Home settings. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class WeatherShellTest {
    @get:JUnitRule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:JUnitRule
    val timeout = WatchdogTimeout(seconds = 120)

    private val perms = FakePermissions()
    private lateinit var deps: WeatherDeps
    private lateinit var state: ShellState
    private lateinit var model: ShellData

    private fun res(id: Int) = compose.activity.getString(id)

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitForTag(tag: String) = compose.waitUntil(5_000) { exists(tag) }

    private fun waitNoTag(tag: String) = compose.waitUntil(5_000) { !exists(tag) }

    // Absence cannot be waited for: give foreground work off the main thread time to run.
    private fun settle() {
        compose.waitForIdle()
        Thread.sleep(200)
        compose.waitForIdle()
    }

    private fun makeDeps(weather: Weather, data: LauncherData = LauncherData(), granted: Boolean = false): WeatherDeps {
        val base = FakeDependencies(data, emptyList())
        if (granted) base.grantedPermissions += LOCATION
        return WeatherDeps(base, weather)
    }

    private fun show(d: WeatherDeps) {
        deps = d
        state = ShellState()
        model = ShellData(d, Dispatchers.IO)
        compose.setContent { LauncherShell(d, state = state, model = model, permissions = perms.factory) }
        compose.waitUntil(5_000) { exists("clock") }
    }

    private fun openSettingsHome() {
        compose.runOnUiThread { deps.base.session.navigate(Screen.Settings) }
        waitForTag("settings-root")
        compose.onNodeWithText(res(R.string.settings_home)).performClick()
        waitForTag("settings-home")
    }

    private fun toggleWeather() {
        compose.onNodeWithTag("toggle-weather").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private val weatherOn = LauncherData(settings = Settings(weatherEnabled = true))

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun openSheet(weather: FakeWeather, nowMs: Long): WeatherDeps {
        val d = makeDeps(weather, weatherOn, granted = true)
        show(d)
        compose.waitUntil(5_000) { weather.calls.get() == 1 && model.weather.value is WeatherState.Showing }
        waitForTag("home-weather")
        compose.onNodeWithTag("home-weather").performClick()
        waitForTag("weather-sheet")
        return d
    }

    private fun sheetState(nowMs: Long) = weatherShowing(periods = listOf(period(nowMs, 0, true), period(nowMs, 12, false)))

    @Test
    fun tapping_the_weather_opens_the_sheet_and_back_closes_it() {
        val nowMs = FakeDependencies(LauncherData(), emptyList()).clock.nowMs()
        val weather = FakeWeather(sheetState(nowMs))
        openSheet(weather, nowMs)
        assertEquals(Overlay.Weather, state.overlay.value)
        back()
        waitNoTag("weather-sheet")
        assertEquals(Overlay.None, state.overlay.value)
    }

    @Test
    fun holding_the_weather_forces_a_refresh_and_says_so_without_opening_the_sheet() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, weatherOn, granted = true))
        waitForTag("home-weather")
        compose.onNodeWithTag("home-weather").performTouchInput { longClick() }
        compose.waitUntil(5_000) { weather.forced.get() == 1 }
        compose.waitUntil(5_000) { model.weather.value is WeatherState.Showing }
        assertEquals(Overlay.None, state.overlay.value)
        assertEquals(1, weather.calls.get())
    }

    @Test
    fun a_failed_held_refresh_says_so() {
        val weather = FakeWeather(weatherShowing()).apply { forcedResult = (result as WeatherState.Showing).copy(stale = true) }
        show(makeDeps(weather, weatherOn, granted = true))
        waitForTag("home-weather")
        compose.onNodeWithTag("home-weather").performTouchInput { longClick() }
        compose.waitUntil(5_000) { state.message.value == ShellMessage.Notice(res(R.string.home_weather_refresh_failed)) }
    }

    @Test
    fun the_sheet_loads_the_series_and_shows_a_graph_for_an_expanded_row() {
        val nowMs = FakeDependencies(LauncherData(), emptyList()).clock.nowMs()
        val weather = FakeWeather(sheetState(nowMs), seriesAt(nowMs))
        openSheet(weather, nowMs)
        compose.waitUntil(5_000) { weather.seriesCalls.get() == 1 }
        val key = Instant.ofEpochMilli(nowMs).toEpochMilli().toString()
        compose.onNodeWithTag("weather-row-$key").performClick()
        waitForTag("period-graph")
    }

    @Test
    fun the_sheet_closes_if_weather_stops_showing() {
        val nowMs = FakeDependencies(LauncherData(), emptyList()).clock.nowMs()
        val weather = FakeWeather(sheetState(nowMs))
        openSheet(weather, nowMs)
        compose.runOnUiThread { model.clearWeather() }
        waitNoTag("weather-sheet")
        assertEquals(Overlay.None, state.overlay.value)
    }

    @Test
    fun opening_the_sheet_never_calls_refreshIfStale() {
        val nowMs = FakeDependencies(LauncherData(), emptyList()).clock.nowMs()
        val weather = FakeWeather(sheetState(nowMs))
        openSheet(weather, nowMs)
        settle()
        assertEquals(1, weather.calls.get())
    }

    @Test
    fun foreground_with_weather_on_and_permission_fetches_once_and_shows_it_on_home() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, weatherOn, granted = true))
        compose.waitUntil(5_000) { weather.calls.get() == 1 && model.weather.value is WeatherState.Showing }
        waitForTag("home-weather")
        settle()
        assertEquals(1, weather.calls.get())
        assertTrue(model.weather.value is WeatherState.Showing)
    }

    @Test
    fun enabled_without_permission_makes_no_call_and_hides_home_weather() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, weatherOn))
        settle()
        assertEquals(0, weather.calls.get())
        assertNull(model.weather.value)
        assertFalse(exists("home-weather"))
    }

    @Test
    fun disabled_with_permission_makes_no_call() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, LauncherData(), granted = true))
        settle()
        assertEquals(0, weather.calls.get())
        assertNull(model.weather.value)
        assertFalse(exists("home-weather"))
    }

    @Test
    fun revoking_permission_between_foregrounds_hides_home_and_makes_no_call() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, weatherOn, granted = true))
        compose.waitUntil(5_000) { weather.calls.get() == 1 && model.weather.value is WeatherState.Showing }
        waitForTag("home-weather")
        deps.base.grantedPermissions -= LOCATION
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { model.weather.value == null }
        waitNoTag("home-weather")
        settle()
        assertEquals(1, weather.calls.get())
    }

    @Test
    fun switching_on_without_permission_asks_only_for_location_and_enables_on_grant() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather))
        openSettingsHome()
        toggleWeather()
        compose.waitUntil(5_000) { perms.requests.isNotEmpty() }
        assertEquals(listOf(LOCATION), perms.requests)
        assertFalse(deps.base.fakeStore.data.settings.weatherEnabled)
        assertEquals(0, weather.calls.get())
        deps.base.grantedPermissions += LOCATION
        compose.runOnUiThread { perms.deliver(LOCATION, true) }
        compose.waitUntil(5_000) { deps.base.fakeStore.data.settings.weatherEnabled && weather.calls.get() == 1 }
        compose.waitUntil(5_000) { model.weather.value is WeatherState.Showing }
    }

    @Test
    fun denial_leaves_weather_off_and_reports_permission_denied() {
        val weather = FakeWeather(weatherShowing())
        // A first refusal still leaves the dialog available on a later try.
        perms.rationale += LOCATION
        show(makeDeps(weather))
        openSettingsHome()
        toggleWeather()
        compose.waitUntil(5_000) { perms.requests == listOf(LOCATION) }
        compose.runOnUiThread { perms.deliver(LOCATION, false) }
        compose.waitUntil(5_000) { model.weatherAskedAndDenied }
        waitForTag("weather-status")
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOff()
        compose.onNodeWithText(res(R.string.settings_weather_denied)).assertExists()
        assertFalse(exists("row-weather-system-settings"))
        assertFalse(deps.base.fakeStore.data.settings.weatherEnabled)
        assertEquals(0, weather.calls.get())
        assertNull(model.weather.value)
    }

    @Test
    fun restored_backup_with_weather_on_and_no_permission_requests_nothing_and_shows_denied() {
        val restored = (Backup.import(Backup.export(weatherOn)) as ImportResult.Ok).data
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, restored))
        openSettingsHome()
        settle()
        assertTrue(perms.requests.isEmpty())
        assertEquals(0, weather.calls.get())
        assertNull(model.weather.value)
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOff()
        compose.onNodeWithTag("weather-status").performScrollTo().assertExists()
        compose.onNodeWithText(res(R.string.settings_weather_denied)).assertExists()
        assertFalse(exists("row-weather-system-settings"))
        assertTrue(deps.base.fakeStore.data.settings.weatherEnabled)
    }

    @Test
    fun out_of_coverage_hides_home_weather_and_says_so_in_settings() {
        val weather = FakeWeather(WeatherState.OutOfCoverage)
        show(makeDeps(weather, weatherOn, granted = true))
        compose.waitUntil(5_000) { weather.calls.get() == 1 && model.weather.value == WeatherState.OutOfCoverage }
        compose.waitForIdle()
        assertFalse(exists("home-weather"))
        openSettingsHome()
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOn()
        compose.onNodeWithTag("weather-status").performScrollTo().assertExists()
        compose.onNodeWithText(res(R.string.settings_weather_no_coverage)).assertExists()
    }

    @Test
    fun lifecycle_revokes_hides_without_a_call_and_regrant_refreshes_and_shows_settings_on() {
        val weather = FakeWeather(weatherShowing())
        show(makeDeps(weather, weatherOn, granted = true))
        compose.waitUntil(5_000) { weather.calls.get() == 1 && model.weather.value is WeatherState.Showing }
        waitForTag("home-weather")
        deps.base.grantedPermissions -= LOCATION
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { model.weather.value == null }
        waitNoTag("home-weather")
        settle()
        assertEquals(1, weather.calls.get())

        deps.base.grantedPermissions += LOCATION
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { weather.calls.get() == 2 && model.weather.value is WeatherState.Showing }
        waitForTag("home-weather")
        openSettingsHome()
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOn()
        assertFalse(exists("weather-status"))
        assertFalse(exists("row-weather-system-settings"))
    }

    @Test
    fun switching_off_while_a_refresh_is_in_flight_keeps_home_hidden() {
        val weather = DelayedWeather(weatherShowing())
        show(makeDeps(weather, weatherOn, granted = true))
        compose.waitUntil(5_000) { weather.started.isCompleted }
        openSettingsHome()
        toggleWeather()
        compose.waitUntil(5_000) { !deps.base.fakeStore.data.settings.weatherEnabled }
        assertNull(model.weather.value)
        weather.gate.complete(Unit)
        compose.waitUntil(5_000) { weather.returns.get() == 1 }
        settle()
        assertNull(model.weather.value)
        compose.runOnUiThread { deps.base.session.navigate(Screen.Home) }
        waitNoTag("settings-home")
        compose.waitForIdle()
        assertFalse(exists("home-weather"))
    }

    @Test
    fun revoking_permission_while_a_refresh_is_in_flight_keeps_home_hidden() {
        val weather = DelayedWeather(weatherShowing())
        show(makeDeps(weather, weatherOn, granted = true))
        compose.waitUntil(5_000) { weather.started.isCompleted }
        deps.base.grantedPermissions -= LOCATION
        weather.gate.complete(Unit)
        compose.waitUntil(5_000) { weather.returns.get() == 1 }
        settle()
        assertNull(model.weather.value)
        assertFalse(exists("home-weather"))
    }

    @Test
    fun a_permanent_denial_still_shows_the_system_settings_row_after_reentering_settings() {
        val weather = FakeWeather(weatherShowing())
        perms.rationale += LOCATION
        show(makeDeps(weather))
        openSettingsHome()
        toggleWeather()
        compose.waitUntil(5_000) { perms.requests == listOf(LOCATION) }
        perms.rationale -= LOCATION
        compose.runOnUiThread { perms.deliver(LOCATION, false) }
        compose.waitUntil(5_000) { model.weatherAskedAndDenied }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitForTag("row-weather-system-settings")
        assertTrue(model.weatherAskedAndDenied)
        assertFalse(deps.base.fakeStore.data.settings.weatherEnabled)

        // Leave Settings entirely and come back: the denied bit lives in ShellData, not the page.
        compose.runOnUiThread { deps.base.session.navigate(Screen.Home) }
        compose.waitUntil(5_000) { !exists("settings-home") }
        compose.runOnUiThread { deps.base.session.navigate(Screen.Settings) }
        waitForTag("settings-home")
        compose.onNodeWithTag("row-weather-system-settings").performScrollTo().assertExists()
        compose.onNodeWithTag("toggle-weather").performScrollTo().assertIsOff()
        assertEquals(0, weather.calls.get())
    }

    @Test
    fun a_backup_export_keeps_the_weather_settings_and_no_forecast_data() {
        val json = Backup.export(LauncherData(settings = Settings(weatherEnabled = true, weatherRefreshMinutes = 60)))
        assertTrue(json.contains("\"weatherEnabled\":true"))
        assertTrue(json.contains("\"weatherRefreshMinutes\":60"))
        for (word in listOf("forecast", "temperatureC", "highC", "lowC", "fetchedAt", "weatherAskedAndDenied")) {
            assertFalse(word, json.contains(word))
        }
    }
}
