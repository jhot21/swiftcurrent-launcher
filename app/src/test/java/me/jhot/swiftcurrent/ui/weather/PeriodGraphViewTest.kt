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
    fun a_panel_with_no_values_is_not_in_the_model() {
        val panels = graphPanels(graph(temperature = List(12) { 50.0 }), chicago, Locale.US)
        assertEquals(listOf(PanelKind.TEMPERATURE), panels.map { it.kind })
        assertTrue(graphPanels(graph(), chicago, Locale.US).isEmpty())
    }

    @Test
    fun the_gust_line_exists_only_when_gusts_exist() {
        val calm = graph(wind = List(12) { 5.0 })
        val calmWind = graphPanels(calm, chicago, Locale.US).single()
        assertEquals(listOf(LineStyle.SOLID), calmWind.lines.map { it.style })
        val gusty = graphPanels(calm.copyWithGust(), chicago, Locale.US).single()
        assertEquals(listOf(LineStyle.SOLID, LineStyle.DOTTED), gusty.lines.map { it.style })
    }

    private fun PeriodGraph.copyWithGust() = PeriodGraph(
        from, to, temperature, feelsLike, wind, List(12) { if (it == 2) 12.0 else null }, precip, sky, humidity, tempUnit, windUnit,
    )

    @Test
    fun percent_panels_are_precip_bars_and_sky_and_humidity_lines() {
        val panels = graphPanels(full, chicago, Locale.US)
        val precip = panels.single { it.kind == PanelKind.PRECIPITATION }
        assertEquals(12, precip.bars.size)
        assertEquals(20, precip.bars[5])
        assertTrue(precip.lines.isEmpty())
        val sky = panels.single { it.kind == PanelKind.SKY }
        assertEquals(listOf(LineStyle.SOLID, LineStyle.DASHED), sky.lines.map { it.style })
        assertEquals(listOf(false, true), sky.lines.map { it.dim })
        assertTrue(sky.bars.isEmpty())
        assertEquals("0%", sky.minLabel)
        assertEquals("100%", sky.maxLabel)
    }

    @Test
    fun every_panel_has_a_caption_naming_its_dashed_and_dotted_series() {
        val panels = graphPanels(full, chicago, Locale.US).associate { it.kind to it.caption }
        assertEquals(R.string.weather_graph_caption_temperature_feels, panels[PanelKind.TEMPERATURE])
        assertEquals(R.string.weather_graph_caption_wind_gusts, panels[PanelKind.WIND])
        assertEquals(R.string.weather_graph_caption_precip, panels[PanelKind.PRECIPITATION])
        assertEquals(R.string.weather_graph_caption_sky_humidity, panels[PanelKind.SKY])
        val plain = graphPanels(graph(temperature = List(12) { 1.0 }, wind = List(12) { 1.0 }, sky = List(12) { 1 }), chicago, Locale.US)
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
        val ticks = graphPanels(full, chicago, Locale.US).first().ticks
        assertEquals(listOf("6 PM", "12 AM"), ticks.map { it.label.replace(Regex("\\s"), " ") })
        assertEquals(1f / 12f, ticks[0].fraction, 1e-4f)
        assertEquals(7f / 12f, ticks[1].fraction, 1e-4f)
        val tokyo = graphPanels(full, ZoneId.of("Asia/Tokyo"), Locale.US).first().ticks
        assertEquals(listOf("12 PM", "6 PM"), tokyo.map { it.label.replace(Regex("\\s"), " ") })
    }

    @Test
    fun min_and_max_labels_use_display_units() {
        val f = graphPanels(full, chicago, Locale.US)
        assertEquals("17°", f.single { it.kind == PanelKind.TEMPERATURE }.minLabel)
        assertEquals("26°", f.single { it.kind == PanelKind.TEMPERATURE }.maxLabel)
        assertEquals("0 mph", f.single { it.kind == PanelKind.WIND }.minLabel)
        assertEquals("26 mph", f.single { it.kind == PanelKind.WIND }.maxLabel)
        val metric = graphPanels(graph(wind = List(12) { 30.0 }, windUnit = WindUnit.KMH), chicago, Locale.US).single()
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
