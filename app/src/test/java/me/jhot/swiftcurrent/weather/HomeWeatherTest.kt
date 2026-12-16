package me.jhot.swiftcurrent.weather

import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class HomeWeatherTest {
    private val today = LocalDate.of(2026, 12, 15)
    private val zone = ZoneId.of("America/Chicago")
    private val us = Units(TempUnit.F, WindUnit.MPH)
    private val metric = Units(TempUnit.C, WindUnit.KMH)

    private fun day(
        date: LocalDate = today,
        windFromDegrees: Double? = null,
    ) = Day(
        date = date,
        highC = 12.0,
        lowC = 4.0,
        condition = Condition.CLEAR_DAY,
        windKmh = null,
        precipChancePercent = null,
        windFromDegrees = windFromDegrees,
    )

    private fun showing(
        days: List<Day> = listOf(day()),
        stale: Boolean = false,
        condition: Condition = Condition.CLEAR_DAY,
        temperatureC: Double = 10.0,
        windKmh: Double? = null,
    ) = WeatherState.Showing(
        forecast = Forecast(
            current = Current(condition, temperatureC, windKmh),
            days = days,
            zone = zone,
            fetchedAt = Instant.parse("2026-12-15T12:00:00Z"),
        ),
        stale = stale,
    )

    @Test
    fun glyph_comes_from_the_current_condition() {
        val weather = homeWeather(showing(condition = Condition.CLEAR_NIGHT), today, us)
        assertEquals(WeatherGlyph.CLEAR_NIGHT, weather.glyph)
    }

    @Test
    fun temperature_is_the_current_one_not_the_days_high_or_low() {
        assertEquals(50, homeWeather(showing(temperatureC = 10.0), today, us).temp)
        assertEquals(10, homeWeather(showing(temperatureC = 10.0), today, metric).temp)
    }

    @Test
    fun converts_to_fahrenheit_before_rounding() {
        // 21.9 C is 71.42 F, which rounds to 71; rounding 21.9 C to 22 C first would give 72. Catches rounding in C.
        assertEquals(71, homeWeather(showing(temperatureC = 21.9), today, us).temp)
        assertEquals(22, homeWeather(showing(temperatureC = 21.9), today, metric).temp)
    }

    @Test
    fun a_forecast_without_today_still_shows_the_current_weather_just_without_the_arrow() {
        val days = listOf(day(date = today.minusDays(1), windFromDegrees = 90.0), day(date = today.plusDays(1), windFromDegrees = 90.0))
        val weather = homeWeather(showing(days = days, windKmh = 20.0), today, us)
        assertEquals(HomeWind(12, WindUnit.MPH, null), weather.wind)
        assertEquals(50, weather.temp)
    }

    @Test
    fun no_current_wind_means_no_wind_even_when_the_day_has_a_direction() {
        assertNull(homeWeather(showing(days = listOf(day(windFromDegrees = 90.0)), windKmh = null), today, us).wind)
    }

    @Test
    fun calm_wind_is_still_a_wind() {
        assertEquals(HomeWind(0, WindUnit.MPH, null), homeWeather(showing(windKmh = 0.0), today, us).wind)
    }

    @Test
    fun wind_speed_is_reported_in_mph_for_mph_units() {
        assertEquals(30, homeWeather(showing(windKmh = 48.28032), today, us).wind!!.speed)
        assertEquals(WindUnit.MPH, homeWeather(showing(windKmh = 48.28032), today, us).wind!!.unit)
    }

    @Test
    fun wind_speed_is_reported_in_kmh_for_kmh_units() {
        val wind = homeWeather(showing(windKmh = 48.28032), today, metric).wind!!
        assertEquals(48, wind.speed)
        assertEquals(WindUnit.KMH, wind.unit)
    }

    @Test
    fun wind_speed_rounds_to_nearest_not_down() {
        assertEquals(50, homeWeather(showing(windKmh = 50.1), today, metric).wind!!.speed)
        assertEquals(51, homeWeather(showing(windKmh = 50.9), today, metric).wind!!.speed)
        // 50.1 km/h is 31.13 mph and 50.9 km/h is 31.63 mph.
        assertEquals(31, homeWeather(showing(windKmh = 50.1), today, us).wind!!.speed)
        assertEquals(32, homeWeather(showing(windKmh = 50.9), today, us).wind!!.speed)
    }

    @Test
    fun wind_direction_is_turned_toward_where_the_wind_blows() {
        assertEquals(180.0, windTo(0.0), 0.0)
        assertEquals(270.0, windTo(90.0), 0.0)
        assertEquals(0.0, windTo(180.0), 0.0)
        assertEquals(90.0, windTo(270.0), 0.0)
        assertEquals(135.0, windTo(315.0), 0.0)
    }

    @Test
    fun stale_is_carried_through() {
        assertTrue(homeWeather(showing(stale = true), today, us).stale)
        assertEquals(false, homeWeather(showing(stale = false), today, us).stale)
    }

    @Test
    fun temp_unit_follows_units() {
        assertEquals(TempUnit.F, homeWeather(showing(), today, us).tempUnit)
        assertEquals(TempUnit.C, homeWeather(showing(), today, metric).tempUnit)
    }

    @Test
    fun wind_arrow_uses_eight_45_degree_sectors_centred_on_compass_points() {
        assertEquals('↑', windArrow(0.0))
        assertEquals('↗', windArrow(44.0))
        assertEquals('→', windArrow(90.0))
        assertEquals('↓', windArrow(180.0))
        assertEquals('↖', windArrow(315.0))
        assertEquals('↑', windArrow(359.0))
        assertEquals('↗', windArrow(45.0))
        assertEquals('↘', windArrow(135.0))
        assertEquals('↙', windArrow(225.0))
        assertEquals('←', windArrow(270.0))
        assertEquals('↑', windArrow(360.0))
    }

    @Test
    fun locale_units_match_the_three_well_known_cases() {
        assertEquals(Units(TempUnit.F, WindUnit.MPH), Units.of(Locale.US))
        assertEquals(Units(TempUnit.C, WindUnit.MPH), Units.of(Locale.UK))
        assertEquals(Units(TempUnit.C, WindUnit.KMH), Units.of(Locale.GERMANY))
        assertEquals(Units(TempUnit.F, WindUnit.KMH), Units.of(Locale("en", "BS")))
    }

    @Test
    fun every_country_in_both_explicit_sets_gets_the_expected_units() {
        val fahrenheit = listOf("US", "PR", "GU", "VI", "AS", "MP", "BS", "BZ", "KY", "PW", "LR")
        val mph = listOf("US", "GB", "PR", "GU", "VI", "AS", "MP", "LR")
        for (country in fahrenheit + mph) {
            val units = Units.of(Locale("en", country))
            assertEquals(
                "temperature for $country",
                if (country in fahrenheit) TempUnit.F else TempUnit.C,
                units.temp,
            )
            assertEquals(
                "wind for $country",
                if (country in mph) WindUnit.MPH else WindUnit.KMH,
                units.wind,
            )
        }
        for (country in fahrenheit) {
            assertEquals("$country is not metric", TempUnit.F, Units.of(Locale("en", country)).temp)
        }
        for (country in mph) {
            assertEquals("$country is not km/h", WindUnit.MPH, Units.of(Locale("en", country)).wind)
        }
    }

    private fun windTo(fromDegrees: Double): Double =
        homeWeather(showing(days = listOf(day(windFromDegrees = fromDegrees)), windKmh = 40.0), today, us).wind!!.toDegrees!!

    @Test
    fun wind_arrow_sector_boundaries() {
        assertEquals('↑', windArrow(22.4))
        assertEquals('↗', windArrow(22.6))
        assertEquals('↗', windArrow(67.4))
        assertEquals('→', windArrow(67.6))
        assertEquals('↖', windArrow(337.4))
        assertEquals('↑', windArrow(337.6))
    }

    @Test
    fun the_split_unit_countries_keep_their_own_units_through_the_readout() {
        val bahamas = homeWeather(showing(windKmh = 32.0), today, Units.of(Locale("en", "BS")))
        val britain = homeWeather(showing(windKmh = 32.2), today, Units.of(Locale.UK))
        assertEquals(HomeWind(32, WindUnit.KMH, null), bahamas.wind)
        assertEquals(TempUnit.F, bahamas.tempUnit)
        assertEquals(HomeWind(20, WindUnit.MPH, null), britain.wind)
        assertEquals(TempUnit.C, britain.tempUnit)
    }

    @Test
    fun countries_outside_the_two_sets_are_celsius_and_kmh() {
        for (country in listOf("CA", "MX", "FR", "AU", "JP", "IN", "BR", "ZA")) {
            assertEquals(country, Units(TempUnit.C, WindUnit.KMH), Units.of(Locale("", country)))
        }
    }
}
