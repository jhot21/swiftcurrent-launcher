package me.jhot.swiftcurrent.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class NwsForecastTest {
    private val forecastJson = javaClass.getResource("/weather/forecast.json")!!.readText()
    private val hourlyJson = javaClass.getResource("/weather/hourly.json")!!.readText()
    private val zone = ZoneId.of("America/Chicago")

    private fun period(
        start: String,
        end: String,
        isDaytime: Boolean,
        temperatureC: Double,
        windKmh: Double?,
        precip: Int?,
        shortForecast: String,
        windFromDegrees: Double? = null,
    ) = NwsPeriod(
        start = ZonedDateTime.of(OffsetDateTime.parse(start).toLocalDateTime(), ZoneOffset.of("-06:00")),
        end = ZonedDateTime.of(OffsetDateTime.parse(end).toLocalDateTime(), ZoneOffset.of("-06:00")),
        isDaytime = isDaytime,
        temperatureC = temperatureC,
        windKmh = windKmh,
        precipChancePercent = precip,
        shortForecast = shortForecast,
        windFromDegrees = windFromDegrees,
    )

    private fun periodJson(windDirection: String?): String {
        val windDirectionField = windDirection?.let { """, "windDirection": "$it"""" } ?: ""
        return """
            {"properties": {"periods": [{
                "startTime": "2026-12-15T17:00:00-06:00",
                "endTime": "2026-12-15T18:00:00-06:00",
                "isDaytime": true,
                "temperature": 41,
                "temperatureUnit": "F",
                "windSpeed": "5 mph"$windDirectionField,
                "shortForecast": "Sunny"
            }]}}
        """.trimIndent()
    }

    @Test
    fun parses_six_periods_and_converts_fahrenheit_to_celsius() {
        val periods = parsePeriods(forecastJson)!!
        assertEquals(6, periods.size)
        val first = periods[0]
        assertEquals(5.0, first.temperatureC, 0.001)
        assertEquals(true, first.isDaytime)
        assertEquals("Sunny", first.shortForecast)
        assertEquals(Instant.parse("2026-12-15T23:00:00Z"), first.start.toInstant())
        assertEquals(0, first.precipChancePercent)
    }

    @Test
    fun unparseable_json_is_null() {
        assertNull(parsePeriods("not json"))
    }

    @Test
    fun compass_to_degrees_maps_sixteen_points_and_rejects_other_text() {
        val points = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        points.forEachIndexed { i, name -> assertEquals(name, i * 22.5, compassToDegrees(name)!!, 0.0) }
        assertNull(compassToDegrees(""))
        assertNull(compassToDegrees("calm"))
        assertNull(compassToDegrees("X"))
    }

    @Test
    fun period_wind_direction_is_carried_to_the_reduced_day() {
        val periods = parsePeriods(periodJson("NW"))!!
        assertEquals(315.0, periods.single().windFromDegrees!!, 0.0)
        val day = reduceDays(periods, zone).single()
        assertEquals(315.0, day.windFromDegrees!!, 0.0)
    }

    @Test
    fun period_without_wind_direction_yields_null() {
        val periods = parsePeriods(periodJson(null))!!
        assertNull(periods.single().windFromDegrees)
        assertNull(reduceDays(periods, zone).single().windFromDegrees)
    }

    @Test
    fun parses_wind_text_to_kmh() {
        assertEquals(16.09, parseWindKmh("5 to 10 mph")!!, 0.01)
        assertEquals(8.05, parseWindKmh("5 mph")!!, 0.01)
        assertNull(parseWindKmh("Calm"))
    }

    @Test
    fun reduces_fixture_days_from_daytime_high_and_nighttime_low() {
        val days = reduceDays(parsePeriods(forecastJson)!!, zone)
        assertEquals(3, days.size)
        val day0 = days[0]
        assertEquals(LocalDate.of(2026, 12, 15), day0.date)
        assertEquals(5.0, day0.highC!!, 0.001)
        assertEquals(-3.8889, day0.lowC!!, 0.001)
        assertEquals(Condition.CLEAR_DAY, day0.condition)
        assertEquals(8.04672, day0.windKmh!!, 0.001)
        assertEquals(0, day0.precipChancePercent)

        val day1 = days[1]
        assertEquals(LocalDate.of(2026, 12, 16), day1.date)
        assertEquals(5.0, day1.highC!!, 0.001)
        assertEquals(-4.4444, day1.lowC!!, 0.001)
        assertEquals(Condition.SNOW, day1.condition)
        assertEquals(24.14016, day1.windKmh!!, 0.01)
        assertEquals(58, day1.precipChancePercent)
    }

    @Test
    fun first_period_at_night_leaves_the_high_null() {
        val periods = listOf(
            period(
                "2026-12-15T18:00:00-06:00",
                "2026-12-16T06:00:00-06:00",
                isDaytime = false,
                temperatureC = -3.9,
                windKmh = 12.0,
                precip = 20,
                shortForecast = "Clear",
            ),
        )
        val days = reduceDays(periods, zone)
        assertEquals(1, days.size)
        assertNull(days[0].highC)
        assertEquals(-3.9, days[0].lowC!!, 0.001)
        assertEquals(Condition.CLEAR_NIGHT, days[0].condition)
        assertEquals(12.0, days[0].windKmh!!, 0.001)
        assertEquals(20, days[0].precipChancePercent)
    }

    @Test
    fun night_period_supplies_details_when_no_daytime_period_exists() {
        val periods = listOf(
            period(
                "2026-12-15T18:00:00-06:00",
                "2026-12-16T06:00:00-06:00",
                isDaytime = false,
                temperatureC = 2.0,
                windKmh = 30.0,
                precip = null,
                shortForecast = "Patchy Fog",
            ),
        )
        val day = reduceDays(periods, zone).single()
        assertEquals(Condition.FOG, day.condition)
        assertEquals(30.0, day.windKmh!!, 0.001)
        assertNull(day.precipChancePercent)
    }

    @Test
    fun current_from_picks_the_period_covering_now() {
        val hourly = parsePeriods(hourlyJson)!!
        val mid = Instant.parse("2026-12-16T00:30:00Z")
        assertEquals(0.5556, currentFrom(hourly, mid)!!.temperatureC, 0.001)
        assertEquals("Clear", currentFrom(hourly, mid)!!.shortForecast)
        val before = Instant.parse("2026-12-15T22:00:00Z")
        assertNull(currentFrom(hourly, before))
    }

    @Test
    fun parsePeriods_keeps_detailed_text() {
        val periods = parsePeriods(forecastJson)!!
        assertEquals("Sunny, with a high near 41. South wind around 5 mph.", periods[0].text)
    }

    @Test
    fun parsePeriods_blank_or_absent_text_is_null() {
        assertNull(parsePeriods(hourlyJson)!!.first().text)
        assertNull(parsePeriods(periodJson(windDirection = null))!!.single().text)
    }

    @Test
    fun toPeriods_drops_periods_that_ended_before_now() {
        val periods = parsePeriods(forecastJson)!!
        val atEnd = Instant.parse("2026-12-16T00:00:00Z")
        val kept = toPeriods(periods, atEnd)
        assertEquals(5, kept.size)
        assertEquals(Instant.parse("2026-12-16T00:00:00Z"), kept.first().start)
        assertEquals(6, toPeriods(periods, Instant.parse("2026-12-15T23:59:59Z")).size)
    }

    @Test
    fun toPeriods_keeps_order_and_maps_condition_from_short_forecast_and_isDaytime() {
        val periods = parsePeriods(forecastJson)!!
        val mapped = toPeriods(periods, Instant.parse("2026-12-15T23:30:00Z"))
        assertEquals(periods.map { it.start.toInstant() }, mapped.map { it.start })
        assertEquals(periods.map { it.end.toInstant() }, mapped.map { it.end })
        assertEquals(Condition.CLEAR_DAY, mapped[0].condition)
        assertEquals(true, mapped[0].isDaytime)
        assertEquals(Condition.PARTLY_CLOUDY_NIGHT, mapped[1].condition)
        assertEquals(false, mapped[1].isDaytime)
        assertEquals(5.0, mapped[0].temperatureC, 0.001)
        assertEquals("Sunny, with a high near 41. South wind around 5 mph.", mapped[0].text)
        assertEquals(0, mapped[0].precipChancePercent)
        assertEquals(180.0, mapped[0].windFromDegrees!!, 0.0)
        assertEquals(8.04672, mapped[0].windKmh!!, 0.001)
    }
}
