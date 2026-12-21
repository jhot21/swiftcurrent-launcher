package me.jhot.swiftcurrent.ui.weather

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

/** Picking a point on the open row's graph: one cursor across every panel, kept until moved or the row closes. */
@RunWith(AndroidJUnit4::class)
class WeatherSheetScrubTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("America/Chicago")
    private val now = Instant.parse("2026-12-16T15:00:00Z")
    private val units = Units(TempUnit.F, WindUnit.MPH)

    private fun row(key: String, startHour: Int) = ForecastRow(
        key, PeriodLabel.Today, true, 40, TempUnit.F, Condition.CLEAR_DAY, WeatherGlyph.CLEAR_DAY, "Sunny.",
        Period(
            now.plusSeconds(startHour * 3600L), now.plusSeconds((startHour + 12) * 3600L), true, 5.0,
            Condition.CLEAR_DAY, null, null, null, null,
        ),
    )

    // Every panel kind has data, so one touch has to show a readout on each of the four.
    private val series = ForecastSeries(
        version = 1, fetchedAt = now, start = now,
        temperatureC = List(72) { 5.0 + it % 10 }, feelsLikeC = List(72) { 3.0 + it % 10 },
        windKmh = List(72) { 10.0 + it % 7 }, gustKmh = List(72) { 20.0 + it % 5 },
        precipChancePercent = List(72) { (it * 7) % 100 }, skyCoverPercent = List(72) { 40 },
        humidityPercent = List(72) { 70 },
    )

    private val kinds = listOf("graph-temperature", "graph-wind", "graph-precipitation", "graph-sky")

    private fun withSlop(base: ViewConfiguration, slop: Float): ViewConfiguration = object : ViewConfiguration by base {
        override val touchSlop: Float = slop
    }

    // Enough rows that the sheet has something to scroll once the first is open. The test environment's touch slop
    // is 16dp; a phone's is about 8dp, which is what decides who sees a drag first, so a test can set it.
    private fun show(rowCount: Int = 12, slop: Float? = null) = compose.setContent {
        val base = LocalViewConfiguration.current
        CompositionLocalProvider(LocalViewConfiguration provides if (slop == null) base else withSlop(base, slop)) {
            WeatherSheet(List(rowCount) { row("r$it", it * 12) }, units, now, zone, SeriesLoad.Loaded(series), null, onDismiss = {})
        }
    }

    private fun readoutNode(kind: String) = compose.onNodeWithTag("graph-readout-$kind", useUnmergedTree = true)

    private fun readout(kind: String): String =
        readoutNode(kind).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }.replace(Regex("\\s"), " ")

    private fun open(key: String = "r0") {
        compose.onNodeWithTag("weather-row-$key").performClick()
        compose.waitForIdle()
    }

    private fun tapAt(kind: String, fraction: Float) =
        compose.onNodeWithTag(kind, useUnmergedTree = true).performTouchInput { click(Offset(width * fraction, height / 2f)) }

    private fun noReadouts() = kinds.forEach { readoutNode(it).assertDoesNotExist() }

    @Test
    fun nothing_is_picked_until_the_graph_is_touched() {
        show()
        open()
        noReadouts()
    }

    @Test
    fun a_tap_shows_the_same_time_on_every_panel() {
        show()
        open()
        tapAt("graph-temperature", 0.4f)
        val times = kinds.map { readout(it).substringBefore(" · ") }
        assertTrue(times.first().matches(Regex("\\d{1,2}:\\d{2} [AP]M")))
        assertEquals(1, times.toSet().size)
        assertTrue(readout("graph-temperature").endsWith("°") || readout("graph-temperature").contains("°"))
        assertTrue(readout("graph-wind").endsWith("mph"))
        assertTrue(readout("graph-precipitation").endsWith("%"))
    }

    @Test
    fun the_pick_stays_after_the_finger_lifts_and_a_second_touch_moves_it() {
        show()
        open()
        tapAt("graph-wind", 0.3f)
        val first = readout("graph-temperature")
        compose.waitForIdle()
        assertEquals(first, readout("graph-temperature"))
        tapAt("graph-temperature", 0.8f)
        assertNotEquals(first, readout("graph-temperature"))
    }

    @Test
    fun sliding_sideways_follows_the_finger() {
        show()
        open()
        compose.onNodeWithTag("graph-temperature", useUnmergedTree = true).performTouchInput {
            down(Offset(width * 0.2f, height / 2f))
            moveBy(Offset(width * 0.1f, 0f))
            moveBy(Offset(width * 0.2f, 0f))
        }
        val midway = readout("graph-temperature")
        compose.onNodeWithTag("graph-temperature", useUnmergedTree = true).performTouchInput {
            moveBy(Offset(width * 0.3f, 0f))
            up()
        }
        assertNotEquals(midway, readout("graph-temperature"))
        assertEquals(readout("graph-temperature").substringBefore(" · "), readout("graph-wind").substringBefore(" · "))
    }

    @Test
    fun closing_the_row_clears_the_pick_even_if_it_is_reopened_straight_away() {
        show()
        open()
        tapAt("graph-temperature", 0.5f)
        readoutNode("graph-temperature").assertExists()
        compose.onNodeWithTag("weather-row-r0").performClick()
        compose.onNodeWithTag("weather-row-r0").performClick()
        compose.waitForIdle()
        noReadouts()
    }

    @Test
    fun opening_another_row_starts_without_a_pick() {
        show()
        open()
        tapAt("graph-temperature", 0.5f)
        open("r0")
        open("r1")
        noReadouts()
    }

    @Test
    fun a_mostly_vertical_swipe_scrolls_the_sheet_and_picks_nothing() {
        show()
        open()
        val top = { compose.onNodeWithTag("weather-row-r0").fetchSemanticsNode().positionInRoot.y }
        val before = top()
        compose.onNodeWithTag("graph-wind", useUnmergedTree = true).performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue("the sheet should have scrolled", top() < before)
        noReadouts()
    }

    @Test
    fun a_vertical_drag_under_the_graph_s_own_slop_but_over_the_list_s_does_not_pick() {
        show(slop = 8f)
        open()
        val short = with(compose.density) { 9.dp.toPx() }
        compose.onNodeWithTag("graph-wind", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(0f, -short))
            up()
        }
        compose.waitForIdle()
        noReadouts()
    }
}
