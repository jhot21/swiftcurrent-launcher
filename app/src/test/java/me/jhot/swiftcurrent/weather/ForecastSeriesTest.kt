package me.jhot.swiftcurrent.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ForecastSeriesTest {
    private val fetchedAt = Instant.parse("2026-12-16T12:00:00Z")

    private fun period(start: String, end: String) = Period(
        start = Instant.parse(start),
        end = Instant.parse(end),
        isDaytime = true,
        temperatureC = 0.0,
        condition = Condition.CLEAR_DAY,
        text = null,
        precipChancePercent = null,
        windKmh = null,
        windFromDegrees = null,
    )

    private fun grid(vararg series: Pair<String, List<Pair<String, String>>>): Gridpoint {
        val body = series.joinToString(",") { (name, values) ->
            val uom = when (name) {
                "temperature", "apparentTemperature" -> "wmoUnit:degC"
                "windSpeed", "windGust" -> "wmoUnit:km_h-1"
                else -> "wmoUnit:percent"
            }
            val items = values.joinToString(",") { (validTime, value) -> """{"validTime":"$validTime","value":$value}""" }
            """"$name":{"uom":"$uom","values":[$items]}"""
        }
        return parseGridpoint("""{"properties":{$body}}""")!!
    }

    private val threeHours = listOf(period("2026-12-16T17:20:00Z", "2026-12-16T20:00:00Z"))

    @Test
    fun start_is_the_first_period_start_floored_to_the_hour() {
        val series = grid().series(threeHours, fetchedAt)!!

        assertEquals(Instant.parse("2026-12-16T17:00:00Z"), series.start)
        assertEquals(fetchedAt, series.fetchedAt)
        assertEquals(SERIES_VERSION, series.version)
    }

    @Test
    fun count_is_hours_from_start_to_the_last_end_rounded_up() {
        val periods = listOf(period("2026-12-16T17:00:00Z", "2026-12-16T19:30:00Z"))

        val series = grid().series(periods, fetchedAt)!!

        assertEquals(3, series.temperatureC.size)
    }

    @Test
    fun value_at_an_hour_is_the_interval_covering_it_and_null_outside() {
        val grid = grid(
            "temperature" to listOf(
                "2026-12-16T17:00:00+00:00/PT3H" to "5",
                "2026-12-16T21:00:00+00:00/PT1H" to "9",
            ),
        )
        val periods = listOf(period("2026-12-16T17:00:00Z", "2026-12-16T23:00:00Z"))

        val series = grid.series(periods, fetchedAt)!!

        assertEquals(listOf(5.0, 5.0, 5.0, null, 9.0, null), series.temperatureC)
    }

    @Test
    fun an_absent_series_is_an_all_null_list_of_the_same_length() {
        val series = grid().series(threeHours, fetchedAt)!!

        assertEquals(listOf(null, null, null), series.feelsLikeC)
        assertEquals(listOf(null, null, null), series.windKmh)
        assertEquals(listOf(null, null, null), series.gustKmh)
        assertEquals(listOf(null, null, null), series.precipChancePercent)
        assertEquals(listOf(null, null, null), series.skyCoverPercent)
        assertEquals(listOf(null, null, null), series.humidityPercent)
    }

    @Test
    fun count_is_capped_at_192() {
        val periods = listOf(period("2026-12-16T00:00:00Z", "2026-12-30T00:00:00Z"))

        val series = grid().series(periods, fetchedAt)!!

        assertEquals(192, series.temperatureC.size)
    }

    @Test
    fun a_dst_day_counts_real_hours() {
        val zone = ZoneId.of("America/Chicago")
        val start = ZonedDateTime.of(2027, 3, 14, 0, 0, 0, 0, zone).toInstant()
        val end = ZonedDateTime.of(2027, 3, 15, 0, 0, 0, 0, zone).toInstant()

        val series = grid().series(listOf(Period(start, end, true, 0.0, Condition.CLEAR_DAY, null, null, null, null)), fetchedAt)!!

        assertEquals(23, series.temperatureC.size)
    }

    @Test
    fun rounding() {
        val at = "2026-12-16T17:00:00+00:00/PT3H"
        val grid = grid(
            "temperature" to listOf(at to "4.46"),
            "apparentTemperature" to listOf(at to "-1.24"),
            "windSpeed" to listOf(at to "12.34"),
            "windGust" to listOf(at to "20.06"),
            "probabilityOfPrecipitation" to listOf(at to "29.6"),
            "skyCover" to listOf(at to "80.4"),
            "relativeHumidity" to listOf(at to "65.5"),
        )

        val series = grid.series(threeHours, fetchedAt)!!

        assertEquals(4.5, series.temperatureC[0]!!, 0.0)
        assertEquals(-1.2, series.feelsLikeC[0]!!, 0.0)
        assertEquals(12.3, series.windKmh[0]!!, 0.0)
        assertEquals(20.1, series.gustKmh[0]!!, 0.0)
        assertEquals(30, series.precipChancePercent[0])
        assertEquals(80, series.skyCoverPercent[0])
        assertEquals(66, series.humidityPercent[0])
    }

    @Test
    fun no_periods_gives_null() {
        assertNull(grid().series(emptyList(), fetchedAt))
    }
}
