package me.jhot.swiftcurrent.ui.weather

import androidx.test.ext.junit.runners.AndroidJUnit4
import me.jhot.swiftcurrent.weather.PeriodGraph
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class GraphReadoutTest {
    private val from = Instant.parse("2026-12-16T23:00:00Z")
    private val to = Instant.parse("2026-12-17T11:00:00Z")
    private val chicago = ZoneId.of("America/Chicago")

    private fun graph(windUnit: WindUnit = WindUnit.MPH) = PeriodGraph(
        from, to,
        temperature = List(12) { 19.0 + it },
        feelsLike = List(12) { 17.0 + it },
        wind = List(12) { 10.0 + it },
        gust = List(12) { if (it == 3) 26.4 else null },
        precip = List(12) { if (it == 5) 20 else if (it == 6) null else 0 },
        sky = List(12) { 40 },
        humidity = List(12) { if (it == 2) null else 70 },
        tempUnit = TempUnit.F,
        windUnit = windUnit,
    )

    private fun panel(kind: PanelKind, windUnit: WindUnit = WindUnit.MPH) =
        graphPanels(graph(windUnit), chicago, Locale.US, use24h = false).single { it.kind == kind }

    private fun centre(hour: Int) = (hour + 0.5f) / 12
    private fun text(panel: GraphPanel, fraction: Float) = readoutValues(panel, fraction, gap = "–")

    private fun time(fraction: Float, use24h: Boolean = false): String {
        val format = DateTimeFormatter.ofPattern(timePattern(Locale.US, use24h, minutes = true), Locale.US).withZone(chicago)
        return scrubTime(graph(), fraction, format).replace(Regex("\\s"), " ")
    }

    @Test
    fun temperature_reads_the_line_and_the_feels_like_line_in_whole_degrees() {
        assertEquals("19° / 17°", text(panel(PanelKind.TEMPERATURE), centre(0)))
        // Three quarters of the way from hour 0 to hour 1: 19.75 and 17.75.
        assertEquals("20° / 18°", text(panel(PanelKind.TEMPERATURE), centre(0) + 0.75f / 12))
    }

    @Test
    fun wind_shares_one_unit_and_a_gust_gap_reads_as_a_dash() {
        val quarter = centre(3) + 0.25f / 12
        assertEquals("13 / – mph", text(panel(PanelKind.WIND), quarter))
        assertEquals("13 / – km/h", text(panel(PanelKind.WIND, WindUnit.KMH), quarter))
        assertEquals("13 / 26 mph", text(panel(PanelKind.WIND), centre(3)))
    }

    @Test
    fun rain_is_the_bar_under_the_cursor_with_no_interpolation() {
        val rain = panel(PanelKind.PRECIPITATION)
        assertEquals("20%", text(rain, centre(5)))
        assertEquals("20%", text(rain, centre(5) + 0.4f / 12))
        assertEquals("0%", text(rain, centre(4)))
        assertEquals("–", text(rain, centre(6)))
    }

    @Test
    fun sky_and_humidity_read_as_percentages_with_a_dash_for_a_gap() {
        assertEquals("40% / 70%", text(panel(PanelKind.SKY), centre(0)))
        assertEquals("40% / –", text(panel(PanelKind.SKY), centre(2)))
    }

    @Test
    fun the_time_is_in_the_forecast_zone_and_includes_minutes() {
        assertEquals("5:30 PM", time(centre(0)))
        assertEquals("8:45 PM", time(centre(3) + 0.25f / 12))
        assertEquals("20:45", time(centre(3) + 0.25f / 12, use24h = true))
    }

    @Test
    fun the_full_readout_puts_the_time_before_the_values() {
        assertEquals("5:30 PM · 19° / 17°", readoutText(panel(PanelKind.TEMPERATURE), centre(0), "5:30 PM", gap = "–", pattern = "%1\$s · %2\$s"))
    }
}
