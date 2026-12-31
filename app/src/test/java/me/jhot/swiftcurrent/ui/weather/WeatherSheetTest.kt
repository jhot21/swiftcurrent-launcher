package me.jhot.swiftcurrent.ui.weather

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import me.jhot.swiftcurrent.weather.Condition
import me.jhot.swiftcurrent.weather.ForecastRow
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.Period
import me.jhot.swiftcurrent.weather.PeriodLabel
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.Units
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class WeatherSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("America/Chicago")
    private val now = Instant.parse("2026-12-16T15:00:00Z")
    private val units = Units(TempUnit.F, WindUnit.MPH)

    private fun period(startHour: Int, day: Boolean) = Period(
        start = now.plusSeconds(startHour * 3600L), end = now.plusSeconds((startHour + 12) * 3600L),
        isDaytime = day, temperatureC = 5.0, condition = Condition.CLEAR_DAY, text = null,
        precipChancePercent = null, windKmh = null, windFromDegrees = null,
    )

    private fun row(
        key: String, label: PeriodLabel, temp: Int, day: Boolean, text: String? = "Sunny, with a high near $temp.",
        condition: Condition = Condition.CLEAR_DAY, startHour: Int = 0,
    ) = ForecastRow(key, label, day, temp, TempUnit.F, condition, WeatherGlyph.CLEAR_DAY, text, period(startHour, day))

    private val today = row("a", PeriodLabel.Today, 42, day = true)
    private val tonight = row("b", PeriodLabel.Tonight, 19, day = false, text = "Clear, with a low around 19.", startHour = 12)
    private val thursdayNight = row("c", PeriodLabel.Weekday(DayOfWeek.THURSDAY, night = true), 20, day = false, startHour = 36)
    private val friday = row("d", PeriodLabel.Weekday(DayOfWeek.FRIDAY, night = false), 31, day = true, startHour = 48)

    private val series = ForecastSeries(
        version = 1, fetchedAt = now, start = now,
        temperatureC = List(72) { 5.0 }, feelsLikeC = List(72) { null }, windKmh = List(72) { null },
        gustKmh = List(72) { null }, precipChancePercent = List(72) { null },
        skyCoverPercent = List(72) { null }, humidityPercent = List(72) { null },
    )

    private fun show(
        rows: List<ForecastRow> = listOf(today, tonight),
        load: SeriesLoad = SeriesLoad.Loaded(series),
        updatedAt: Instant? = null,
    ) = compose.setContent {
        WeatherSheet(rows, units, now, zone, load, updatedAt, onDismiss = {})
    }

    @Test
    fun shows_label_high_or_low_and_text_per_row() {
        show()
        compose.onNodeWithText("Today · high 42°").assertExists()
        compose.onNodeWithText("Tonight · low 19°").assertExists()
        compose.onNodeWithText("Sunny, with a high near 42.").assertExists()
        compose.onNodeWithText("Clear, with a low around 19.").assertExists()
    }

    @Test
    fun later_periods_show_the_weekday_and_night_suffix() {
        show(listOf(thursdayNight, friday))
        compose.onNodeWithText("Thursday Night · low 20°").assertExists()
        compose.onNodeWithText("Friday · high 31°").assertExists()
    }

    @Test
    fun a_row_without_text_shows_the_condition_name() {
        show(listOf(row("x", PeriodLabel.Today, 40, true, text = null, condition = Condition.PARTLY_CLOUDY_DAY)))
        compose.onNodeWithText("Partly cloudy").assertExists()
    }

    @Test
    fun tapping_a_row_expands_its_graph_and_tapping_again_collapses_it() {
        show()
        compose.onNodeWithTag("weather-graph-area", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.onNodeWithTag("graph-temperature", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("weather-graph-area", useUnmergedTree = true).assertDoesNotExist()
    }

    /** Opens r1 among many rows, taps r2 below it, and returns where r2 is on each of the frames that follow. */
    private fun pathWhenSwitchingToTheRowBelow(): List<Float> {
        show((0 until 14).map { row("r$it", PeriodLabel.Today, it, day = true) })
        compose.onNodeWithTag("weather-row-r1").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("weather-row-r2").performClick()
        return List(120) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("weather-row-r2").fetchSemanticsNode().positionInRoot.y
        }
    }

    // The open graph above collapses while the sheet scrolls, so the two movements must not add up.
    @Test
    fun switching_to_a_row_below_never_carries_it_past_where_it_ends_up() {
        val path = pathWhenSwitchingToTheRowBelow()

        assertTrue("went to ${path.min()} and ended at ${path.last()}", path.min() >= path.last() - 1f)
        val list = compose.onNodeWithTag("weather-sheet", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("ended at ${path.last()}, list starts at ${list.top}", path.last() - list.top < 30f)
    }

    // One movement: the collapse, the new graph and the scroll together, not a collapse, a wait and then a scroll.
    @Test
    fun switching_to_a_row_below_moves_it_without_stopping_until_it_arrives() {
        val path = pathWhenSwitchingToTheRowBelow()

        val moving = path.indexOfFirst { it < path.first() }
        val nearly = path.indexOfFirst { it - path.last() <= 30f }
        for (frame in moving until nearly) {
            assertTrue("stood still at ${path[frame]} on frame $frame", path[frame + 1] < path[frame])
        }
        assertTrue("took $nearly frames", nearly <= 30)
    }

    @Test
    fun only_one_row_is_open_at_a_time() {
        show()
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.onNodeWithTag("weather-row-b").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("weather-graph-area", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun loading_shows_nothing_in_the_graph_area_and_no_empty_message() {
        show(load = SeriesLoad.Loading)
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.onNodeWithText("No graph data").assertDoesNotExist()
        compose.onNodeWithTag("graph-temperature", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun absent_series_shows_no_graph_data() {
        show(load = SeriesLoad.Absent)
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.onNodeWithText("No graph data").assertExists()
    }

    @Test
    fun loaded_series_with_no_values_in_the_window_shows_no_graph_data() {
        show(load = SeriesLoad.Loaded(series.copy(temperatureC = emptyList())))
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.onNodeWithText("No graph data").assertExists()
    }

    @Test
    fun stale_shows_the_last_updated_subtitle_and_fresh_does_not() {
        show(updatedAt = Instant.parse("2026-12-16T14:30:00Z"))
        compose.onNodeWithText("Last updated 8:30 AM · Tap a forecast for details").assertExists()
    }

    @Test
    fun the_last_updated_time_follows_the_phone_s_24_hour_setting() {
        android.provider.Settings.System.putString(
            androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver,
            android.provider.Settings.System.TIME_12_24, "24",
        )
        show(updatedAt = Instant.parse("2026-12-16T20:30:00Z"))
        compose.onNodeWithText("Last updated 14:30 · Tap a forecast for details").assertExists()
    }

    @Test
    fun a_row_click_names_its_action_and_switches_with_its_state() {
        show()
        val label = { compose.onNodeWithTag("weather-row-a").fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label }
        assertEquals("Expand forecast", label())
        compose.onNodeWithTag("weather-row-a").performClick()
        assertEquals("Collapse forecast", label())
    }

    @Test
    fun fresh_has_no_last_updated_subtitle() {
        show(updatedAt = null)
        compose.onNode(hasText("Last updated", substring = true)).assertDoesNotExist()
    }

    @Test
    fun empty_rows_show_the_details_arrive_with_the_next_update_line() {
        show(rows = emptyList())
        compose.onNodeWithText("Forecast details arrive with the next update").assertExists()
    }

    @Test
    fun rows_expose_expanded_state_to_accessibility() {
        show()
        val expanded = { want: Boolean ->
            SemanticsMatcher("expanded=$want") {
                it.config.getOrNull(SemanticsProperties.StateDescription) == (if (want) "Expanded" else "Collapsed")
            }
        }
        compose.onNodeWithTag("weather-row-a").assert(expanded(false))
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.onNodeWithTag("weather-row-a").assert(expanded(true))
    }

    private var dismissed = 0

    private fun showCounting(rows: List<ForecastRow>) = compose.setContent {
        WeatherSheet(rows, units, now, zone, SeriesLoad.Loaded(series), null, onDismiss = { dismissed++ })
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun many() = List(12) { row("r$it", PeriodLabel.Today, 40 + it, day = true) }

    @Test
    fun a_hint_says_forecasts_can_be_tapped() {
        show()
        compose.onNodeWithText("Tap a forecast for details").assertIsDisplayed()
    }

    @Test
    fun there_is_no_hint_without_a_row() {
        show(rows = emptyList())
        compose.onNode(hasText("Tap a forecast", substring = true)).assertDoesNotExist()
    }

    @Test
    fun an_open_row_fills_the_screen_and_closing_it_restores_the_height() {
        show()
        val before = bounds("sheet-surface")

        compose.onNodeWithTag("weather-row-a").performClick()
        compose.waitForIdle()
        assertEquals(0f, bounds("sheet-surface").top, 1f)

        compose.onNodeWithTag("weather-row-a").performClick()
        compose.waitForIdle()
        assertEquals(before, bounds("sheet-surface"))
    }

    @Test
    fun a_closing_row_leaves_no_gap_under_the_sheet_part_way() {
        show()
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        compose.onNodeWithTag("weather-row-a").performClick()
        compose.mainClock.advanceTimeBy(48)

        val bottom = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(bottom, bounds("sheet-surface").bottom, 1f)
    }

    @Test
    fun opening_the_last_row_brings_it_and_its_graph_into_view() {
        show(rows = many())
        compose.onNodeWithTag("weather-sheet", useUnmergedTree = true).performScrollToNode(hasTestTag("weather-row-r11"))

        compose.onNodeWithTag("weather-row-r11").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        compose.onNodeWithTag("weather-row-r11").assertIsDisplayed()
        val graph = compose.onNodeWithTag("weather-graph-area", useUnmergedTree = true).fetchSemanticsNode()
        // Unclipped against clipped: the whole graph is on screen, not just its top edge.
        assertEquals(graph.size.height.toFloat(), graph.boundsInRoot.height, 1f)
    }

    @Test
    fun a_wrapped_hint_does_not_cover_the_first_row() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                WeatherSheet(listOf(today), units, now, zone, SeriesLoad.Loaded(series), now, onDismiss = {})
            }
        }
        val hint = compose.onNode(hasText("Tap a forecast", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$hint overlaps the row", hint.bottom <= bounds("weather-row-a").top + 1f)
    }

    @Test
    fun back_closes_the_open_row_and_then_the_sheet() {
        showCounting(listOf(today, tonight))
        compose.onNodeWithTag("weather-row-a").performClick()
        compose.waitForIdle()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        compose.onNodeWithTag("weather-graph-area", useUnmergedTree = true).assertDoesNotExist()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }
}
