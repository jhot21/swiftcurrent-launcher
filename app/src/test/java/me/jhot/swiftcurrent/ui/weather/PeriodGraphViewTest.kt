package me.jhot.swiftcurrent.ui.weather

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.weather.PeriodGraph
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class PeriodGraphViewTest {
    @get:Rule
    val compose = createComposeRule()

    private val from = Instant.parse("2026-12-16T23:00:00Z")
    private val to = Instant.parse("2026-12-17T11:00:00Z")
    private val chicago = ZoneId.of("America/Chicago")

    private fun graph(
        temperature: List<Double?> = List(12) { null },
        feelsLike: List<Double?> = List(12) { null },
        wind: List<Double?> = List(12) { null },
        gust: List<Double?> = List(12) { null },
        precip: List<Int?> = List(12) { null },
        sky: List<Int?> = List(12) { null },
        humidity: List<Int?> = List(12) { null },
        tempUnit: TempUnit = TempUnit.F,
        windUnit: WindUnit = WindUnit.MPH,
    ) = PeriodGraph(from, to, temperature, feelsLike, wind, gust, precip, sky, humidity, tempUnit, windUnit)

    private val full = graph(
        temperature = List(12) { 19.0 + it * 7.0 / 11 },
        feelsLike = List(12) { 17.0 + it * 7.0 / 11 },
        wind = List(12) { 10.0 + it },
        gust = List(12) { if (it == 3) 26.4 else null },
        precip = List(12) { if (it == 5) 20 else 0 },
        sky = List(12) { 40 },
        humidity = List(12) { 70 },
    )

    @Test
    fun every_panel_carries_where_the_period_ends_as_a_share_of_the_window() {
        val g = full.run {
            PeriodGraph(this@PeriodGraphViewTest.from, this@PeriodGraphViewTest.to, temperature, feelsLike, wind, gust, precip, sky, humidity, tempUnit, windUnit, periodEnd = this@PeriodGraphViewTest.from.plusSeconds(3 * 3600))
        }
        val panels = graphPanels(g, chicago, Locale.US, use24h = false)
        assertEquals(4, panels.size)
        panels.forEach { assertEquals(0.25f, it.periodEndAt!!, 0.0001f) }
        graphPanels(full, chicago, Locale.US, use24h = false).forEach { assertNull(it.periodEndAt) }
    }

    @Test
    fun a_panel_with_no_values_is_not_in_the_model() {
        val panels = graphPanels(graph(temperature = List(12) { 50.0 }), chicago, Locale.US, use24h = false)
        assertEquals(listOf(PanelKind.TEMPERATURE), panels.map { it.kind })
        assertTrue(graphPanels(graph(), chicago, Locale.US, use24h = false).isEmpty())
    }

    @Test
    fun the_gust_line_exists_only_when_gusts_exist() {
        val calm = graph(wind = List(12) { 5.0 })
        val calmWind = graphPanels(calm, chicago, Locale.US, use24h = false).single()
        assertEquals(listOf(LineStyle.SOLID), calmWind.lines.map { it.style })
        val gusty = graphPanels(calm.copyWithGust(), chicago, Locale.US, use24h = false).single()
        assertEquals(listOf(LineStyle.SOLID, LineStyle.DOTTED), gusty.lines.map { it.style })
        assertEquals(listOf(false, true), gusty.lines.map { it.dim })
    }

    private fun PeriodGraph.copyWithGust() = PeriodGraph(
        from, to, temperature, feelsLike, wind, List(12) { if (it == 2) 12.0 else null }, precip, sky, humidity, tempUnit, windUnit,
    )

    @Test
    fun percent_panels_are_precip_bars_and_sky_and_humidity_lines() {
        val panels = graphPanels(full, chicago, Locale.US, use24h = false)
        val precip = panels.single { it.kind == PanelKind.PRECIPITATION }
        assertEquals(12, precip.bars.size)
        assertEquals(20, precip.bars[5])
        assertTrue(precip.lines.isEmpty())
        val sky = panels.single { it.kind == PanelKind.SKY }
        assertEquals(listOf(LineStyle.SOLID, LineStyle.DOTTED), sky.lines.map { it.style })
        assertEquals(listOf(false, true), sky.lines.map { it.dim })
        assertTrue(sky.bars.isEmpty())
        assertEquals("0%", sky.minLabel)
        assertEquals("100%", sky.maxLabel)
    }

    @Test
    fun every_panel_has_a_caption_naming_its_dotted_series() {
        val panels = graphPanels(full, chicago, Locale.US, use24h = false).associate { it.kind to it.caption }
        assertEquals(R.string.weather_graph_caption_temperature_feels, panels[PanelKind.TEMPERATURE])
        assertEquals(R.string.weather_graph_caption_wind_gusts, panels[PanelKind.WIND])
        assertEquals(R.string.weather_graph_caption_precip, panels[PanelKind.PRECIPITATION])
        assertEquals(R.string.weather_graph_caption_sky_humidity, panels[PanelKind.SKY])
        val plain = graphPanels(graph(temperature = List(12) { 1.0 }, wind = List(12) { 1.0 }, sky = List(12) { 1 }), chicago, Locale.US, use24h = false)
        assertEquals(
            listOf(R.string.weather_graph_caption_temperature, R.string.weather_graph_caption_wind, R.string.weather_graph_caption_sky),
            plain.map { it.caption },
        )
    }

    @Test
    fun graph_runs_keep_a_single_hour_and_break_at_gaps() {
        assertEquals(listOf(listOf(3)), graphRuns(listOf(null, null, null, 5.0, null)).map { run -> run.map { it.index } })
        assertEquals(
            listOf(listOf(1, 2), listOf(4, 5)),
            graphRuns(listOf(null, 1.0, 2.0, null, 3.0, 4.0)).map { run -> run.map { it.index } },
        )
        assertEquals(listOf(listOf(0, 1), listOf(3)), graphRuns(listOf(1.0, 2.0, null, 3.0)).map { run -> run.map { it.index } })
        assertTrue(graphRuns(listOf(null, null)).isEmpty())
    }

    @Test
    fun the_spoken_description_leaves_out_precipitation_that_is_always_zero() {
        var shown by mutableStateOf(graph(temperature = List(12) { 10.0 }, precip = List(12) { 0 }))
        compose.setContent { PeriodGraphView(shown, chicago) }
        compose.onNodeWithTag("period-graph").assertContentDescriptionEquals("Temperature 10° to 10°")
    }

    @Test
    fun tick_labels_follow_the_forecast_zone_not_the_device_zone() {
        val ticks = graphPanels(full, chicago, Locale.US, use24h = false).first().ticks
        assertEquals(listOf("6 PM", "12 AM"), ticks.map { it.label.replace(Regex("\\s"), " ") })
        assertEquals(1f / 12f, ticks[0].fraction, 1e-4f)
        assertEquals(7f / 12f, ticks[1].fraction, 1e-4f)
        val tokyo = graphPanels(full, ZoneId.of("Asia/Tokyo"), Locale.US, use24h = false).first().ticks
        assertEquals(listOf("12 PM", "6 PM"), tokyo.map { it.label.replace(Regex("\\s"), " ") })
    }

    private fun windowGraph(from: String, to: String, zone: ZoneId = chicago): PeriodGraph {
        val start = Instant.parse(from)
        val end = Instant.parse(to)
        val hours = ((end.toEpochMilli() - start.toEpochMilli() + 3_599_999) / 3_600_000).toInt()
        return PeriodGraph(
            start, end, List(hours) { 10.0 + it }, List(hours) { null }, List(hours) { null }, List(hours) { null },
            List(hours) { null }, List(hours) { null }, List(hours) { null }, TempUnit.F, WindUnit.MPH,
        )
    }

    @Test
    fun points_sit_at_the_middle_of_their_clipped_hour_as_a_share_of_the_real_span() {
        // 02:30 to 05:30 is three whole hours: centres at 1/6, 1/2 and 5/6, each a third wide.
        val whole = graphPanels(windowGraph("2026-12-17T02:30:00Z", "2026-12-17T05:30:00Z"), chicago, Locale.US, use24h = false).single().slots
        assertEquals(listOf(1f / 6, 1f / 2, 5f / 6), whole.map { it.center })
        assertEquals(listOf(1f / 3, 1f / 3, 1f / 3), whole.map { it.width })
        // 17:00 to 18:20 clips the last hour to 20 minutes: 3/4 and 1/4 of the width.
        val tail = graphPanels(windowGraph("2026-12-17T17:00:00Z", "2026-12-17T18:20:00Z"), chicago, Locale.US, use24h = false).single().slots
        assertEquals(listOf(0.375f, 0.875f), tail.map { it.center })
        assertEquals(listOf(0.75f, 0.25f), tail.map { it.width })
    }

    @Test
    fun a_ten_minute_window_has_one_point_inside_the_canvas() {
        val slots = graphPanels(windowGraph("2026-12-17T17:50:00Z", "2026-12-17T18:00:00Z"), chicago, Locale.US, use24h = false).single().slots
        assertEquals(1, slots.size)
        assertEquals(0.5f, slots.single().center, 1e-6f)
        assertEquals(1f, slots.single().width, 1e-6f)
    }

    @Test
    fun clipped_points_are_monotonic_inside_the_canvas_and_on_the_ticks_time_scale() {
        // 17:10 to 19:00 Chicago (CST): the 18:00 tick is 50 of the 110 minutes in.
        val panel = graphPanels(windowGraph("2026-12-17T23:10:00Z", "2026-12-18T01:00:00Z"), chicago, Locale.US, use24h = false).single()
        val centres = panel.slots.map { it.center }
        assertEquals(centres.sorted(), centres)
        assertTrue(centres.all { it in 0f..1f })
        assertEquals(50f / 110f, panel.ticks.single().fraction, 1e-5f)
        // The first hour spans 17:10 to 18:10, so its centre is 17:40, before the 18:00 tick; the second is 18:10 to 19:00.
        assertEquals(30f / 110f, centres[0], 1e-5f)
        assertEquals((60f + 25f) / 110f, centres[1], 1e-5f)
        assertTrue(centres[0] < panel.ticks.single().fraction && panel.ticks.single().fraction < centres[1])
    }

    @Test
    fun tick_labels_follow_the_phone_s_12_or_24_hour_setting() {
        val twelve = graphPanels(full, chicago, Locale.US, use24h = false).first().ticks.map { it.label.replace(Regex("\\s"), " ") }
        assertEquals(listOf("6 PM", "12 AM"), twelve)
        val twentyFour = graphPanels(full, chicago, Locale.US, use24h = true).first().ticks.map { it.label }
        assertEquals(listOf("18:00", "00:00"), twentyFour)
    }

    @Test
    fun a_calm_wind_panel_sits_on_the_baseline_with_a_floor_on_its_scale() {
        val mph = graphPanels(graph(wind = List(12) { 0.0 }), chicago, Locale.US, use24h = false).single()
        assertEquals("0 mph", mph.minLabel)
        assertEquals("10 mph", mph.maxLabel)
        assertEquals(10.0, mph.rangeMax, 0.0)
        val kmh = graphPanels(graph(wind = List(12) { 3.0 }, windUnit = WindUnit.KMH), chicago, Locale.US, use24h = false).single()
        assertEquals("16 km/h", kmh.maxLabel)
        // A windy period still scales to its own maximum.
        assertEquals(26.0, graphPanels(full, chicago, Locale.US, use24h = false).single { it.kind == PanelKind.WIND }.rangeMax, 0.5)
    }

    @Test
    fun min_and_max_labels_use_display_units() {
        val f = graphPanels(full, chicago, Locale.US, use24h = false)
        assertEquals("17°", f.single { it.kind == PanelKind.TEMPERATURE }.minLabel)
        assertEquals("26°", f.single { it.kind == PanelKind.TEMPERATURE }.maxLabel)
        assertEquals("0 mph", f.single { it.kind == PanelKind.WIND }.minLabel)
        assertEquals("26 mph", f.single { it.kind == PanelKind.WIND }.maxLabel)
        val metric = graphPanels(graph(wind = List(12) { 30.0 }, windUnit = WindUnit.KMH), chicago, Locale.US, use24h = false).single()
        assertEquals("30 km/h", metric.maxLabel)
    }

    @Test
    fun period_graph_exposes_one_spoken_description_summarising_temperature_wind_and_precip_ranges() {
        var shown by mutableStateOf(full)
        compose.setContent { PeriodGraphView(shown, chicago) }
        compose.onNodeWithTag("period-graph")
            .assertContentDescriptionEquals("Temperature 19° to 26°, wind up to 26 mph, precipitation chance up to 20%")
        shown = graph(temperature = List(12) { 10.0 }, wind = List(12) { 40.0 }, windUnit = WindUnit.KMH, tempUnit = TempUnit.C)
        compose.waitForIdle()
        compose.onNodeWithTag("period-graph")
            .assertContentDescriptionEquals("Temperature 10° to 10°, wind up to 40 km/h")
    }

    @Test
    fun a_graph_with_no_panels_draws_nothing() {
        compose.setContent { PeriodGraphView(graph(), chicago) }
        listOf("graph-temperature", "graph-wind", "graph-precipitation", "graph-sky").forEach {
            assertFalse(compose.onAllNodesWithTagExists(it))
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagExists(tag: String) =
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
}
