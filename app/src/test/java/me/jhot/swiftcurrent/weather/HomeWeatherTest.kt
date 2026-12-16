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
        highC: Double? = 12.0,
        lowC: Double? = 4.0,
        condition: Condition = Condition.CLEAR_DAY,
        windKmh: Double? = null,
        precipChancePercent: Int? = null,
        windFromDegrees: Double? = null,
    ) = Day(
        date = date,
        highC = highC,
        lowC = lowC,
        condition = condition,
        windKmh = windKmh,
        precipChancePercent = precipChancePercent,
        windFromDegrees = windFromDegrees,
    )

    private fun showing(
        days: List<Day> = listOf(day()),
        stale: Boolean = false,
        condition: Condition = Condition.CLEAR_DAY,
    ) = WeatherState.Showing(
        forecast = Forecast(
            current = Current(condition, 10.0, null),
            days = days,
            zone = zone,
            fetchedAt = Instant.parse("2026-12-15T12:00:00Z"),
        ),
        stale = stale,
    )

    @Test
    fun glyph_comes_from_the_current_condition_not_the_day() {
        val weather = homeWeather(showing(condition = Condition.CLEAR_NIGHT), today, us)!!
        assertEquals(WeatherGlyph.CLEAR_NIGHT, weather.glyph)
    }

    @Test
    fun high_low_and_note_come_from_todays_day() {
        val other = day(
            date = today.minusDays(1),
            highC = 30.0,
            lowC = 20.0,
            precipChancePercent = 90,
        )
        val todayDay = day(highC = 12.6, lowC = 4.2, precipChancePercent = 40)
        val weather = homeWeather(showing(days = listOf(other, todayDay)), today, us)!!
        assertEquals(55, weather.high)
        assertEquals(40, weather.low)
        assertEquals(TempUnit.F, weather.tempUnit)
        assertEquals(WeatherNote.Precip(40, snow = false), weather.note)
    }

    @Test
    fun missing_today_returns_null() {
        val days = listOf(day(date = today.minusDays(1)), day(date = today.plusDays(1)))
        assertNull(homeWeather(showing(days = days), today, us))
        assertNull(homeWeather(showing(days = emptyList()), today, us))
    }

    @Test
    fun null_high_and_low_degrade_instead_of_dropping_the_glyph() {
        val neither = homeWeather(showing(days = listOf(day(highC = null, lowC = null))), today, us)!!
        assertEquals(WeatherGlyph.CLEAR_DAY, neither.glyph)
        assertNull(neither.high)
        assertNull(neither.low)

        val highOnly = homeWeather(showing(days = listOf(day(highC = 12.0, lowC = null))), today, us)!!
        assertEquals(54, highOnly.high)
        assertNull(highOnly.low)

        val lowOnly = homeWeather(showing(days = listOf(day(highC = null, lowC = 4.0))), today, us)!!
        assertNull(lowOnly.high)
        assertEquals(39, lowOnly.low)
    }

    @Test
    fun stale_is_carried_through() {
        assertTrue(homeWeather(showing(stale = true), today, us)!!.stale)
        assertEquals(false, homeWeather(showing(stale = false), today, us)!!.stale)
    }

    @Test
    fun converts_to_fahrenheit_before_rounding() {
        // 21.9 C is 71.42 F, which rounds to 71; rounding 21.9 C to 22 C first would give 72. Catches rounding in C.
        val weather = homeWeather(showing(days = listOf(day(highC = 21.9, lowC = 10.0))), today, us)!!
        assertEquals(71, weather.high)
        assertEquals(50, weather.low)
        val celsius = homeWeather(showing(days = listOf(day(highC = 21.9, lowC = 10.0))), today, metric)!!
        assertEquals(22, celsius.high)
        assertEquals(10, celsius.low)
    }

    @Test
    fun temp_unit_follows_units() {
        assertEquals(TempUnit.F, homeWeather(showing(), today, us)!!.tempUnit)
        assertEquals(TempUnit.C, homeWeather(showing(), today, metric)!!.tempUnit)
    }

    @Test
    fun precipitation_below_threshold_is_not_a_note() {
        // Catches lowering NOTE_PRECIP_CHANCE_PERCENT or rounding the threshold down.
        val day = day(precipChancePercent = NOTE_PRECIP_CHANCE_PERCENT - 1)
        assertNull(weatherNote(day, us))
    }

    @Test
    fun precipitation_at_threshold_is_a_note() {
        // Catches `>=` becoming `>` in the precipitation threshold test.
        val day = day(precipChancePercent = NOTE_PRECIP_CHANCE_PERCENT)
        assertEquals(WeatherNote.Precip(NOTE_PRECIP_CHANCE_PERCENT, snow = false), weatherNote(day, us))
    }

    @Test
    fun precipitation_marks_snow_only_for_snow_and_blizzard() {
        for (condition in listOf(Condition.SNOW, Condition.BLIZZARD)) {
            assertEquals(
                condition.name,
                WeatherNote.Precip(60, snow = true),
                weatherNote(day(condition = condition, precipChancePercent = 60), us),
            )
        }
        for (condition in listOf(Condition.RAIN, Condition.THUNDERSTORM)) {
            assertEquals(
                condition.name,
                WeatherNote.Precip(60, snow = false),
                weatherNote(day(condition = condition, precipChancePercent = 60), us),
            )
        }
    }

    @Test
    fun precipitation_beats_wind_when_both_apply() {
        val day = day(precipChancePercent = 60, windKmh = 40.0, windFromDegrees = 90.0)
        assertEquals(WeatherNote.Precip(60, snow = false), weatherNote(day, us))
    }

    @Test
    fun wind_just_under_15_mph_is_not_a_note() {
        // 15 mph is 24.14016 km/h; catches comparing after rounding or using the wrong constant.
        val day = day(windKmh = NOTE_WIND_MPH * 1.609344 - 0.01)
        assertNull(weatherNote(day, us))
    }

    @Test
    fun wind_at_and_just_over_15_mph_is_a_note() {
        // Catches `>=` becoming `>` in the wind threshold test.
        val atThreshold = weatherNote(day(windKmh = NOTE_WIND_MPH * 1.609344, windFromDegrees = 0.0), us)
        assertEquals(WeatherNote.Wind(NOTE_WIND_MPH, WindUnit.MPH, 180.0), atThreshold)
        val over = weatherNote(day(windKmh = NOTE_WIND_MPH * 1.609344 + 0.1), us)
        assertEquals(WeatherNote.Wind(NOTE_WIND_MPH, WindUnit.MPH, null), over)
    }

    @Test
    fun wind_speed_is_reported_in_mph_for_mph_units() {
        val day = day(windKmh = 48.28032, windFromDegrees = 315.0)
        assertEquals(WeatherNote.Wind(30, WindUnit.MPH, 135.0), weatherNote(day, us))
    }

    @Test
    fun wind_speed_is_reported_in_kmh_for_kmh_units() {
        val day = day(windKmh = 48.28032, windFromDegrees = 315.0)
        assertEquals(WeatherNote.Wind(48, WindUnit.KMH, 135.0), weatherNote(day, metric))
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
    fun unknown_wind_direction_stays_null() {
        val note = weatherNote(day(windKmh = 48.28032, windFromDegrees = null), us)
        assertEquals(WeatherNote.Wind(30, WindUnit.MPH, null), note)
    }

    @Test
    fun null_precip_chance_and_null_wind_speed_give_no_note() {
        assertNull(weatherNote(day(precipChancePercent = null, windKmh = null), us))
        assertNull(weatherNote(day(precipChancePercent = null, windKmh = 1.0), us))
        assertNull(weatherNote(day(precipChancePercent = 10, windKmh = null), us))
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

    private fun windTo(fromDegrees: Double): Double {
        val note = weatherNote(day(windKmh = 40.0, windFromDegrees = fromDegrees), us)
        return (note as WeatherNote.Wind).toDegrees!!
    }

    @Test
    fun the_thresholds_are_forty_percent_and_fifteen_mph() {
        assertEquals(40, NOTE_PRECIP_CHANCE_PERCENT)
        assertEquals(15, NOTE_WIND_MPH)
    }

    @Test
    fun literal_precipitation_boundaries() {
        assertNull(weatherNote(day(precipChancePercent = 39), us))
        assertEquals(WeatherNote.Precip(40, snow = false), weatherNote(day(precipChancePercent = 40), us))
    }

    @Test
    fun literal_wind_boundaries_in_both_units() {
        // 15 mph is 24.14016 km/h; the test is on the unrounded speed, so 24.1 is out and 24.2 is in.
        assertNull(weatherNote(day(windKmh = 24.1), metric))
        assertNull(weatherNote(day(windKmh = 24.1), us))
        assertEquals(WeatherNote.Wind(24, WindUnit.KMH, null), weatherNote(day(windKmh = 24.2), metric))
        assertEquals(WeatherNote.Wind(15, WindUnit.MPH, null), weatherNote(day(windKmh = 24.2), us))
    }

    @Test
    fun wind_speed_rounds_to_nearest_not_down() {
        assertEquals(50, (weatherNote(day(windKmh = 50.1), metric) as WeatherNote.Wind).speed)
        assertEquals(51, (weatherNote(day(windKmh = 50.9), metric) as WeatherNote.Wind).speed)
        // 50.1 km/h is 31.13 mph and 50.9 km/h is 31.63 mph.
        assertEquals(31, (weatherNote(day(windKmh = 50.1), us) as WeatherNote.Wind).speed)
        assertEquals(32, (weatherNote(day(windKmh = 50.9), us) as WeatherNote.Wind).speed)
    }

    @Test
    fun wind_is_the_note_when_precipitation_is_below_its_threshold() {
        assertEquals(WeatherNote.Wind(40, WindUnit.KMH, null), weatherNote(day(precipChancePercent = 39, windKmh = 40.0), metric))
    }

    @Test
    fun only_snow_and_blizzard_are_snow() {
        for (condition in Condition.entries) {
            val note = weatherNote(day(condition = condition, precipChancePercent = 80), us) as WeatherNote.Precip
            assertEquals(condition.name, condition == Condition.SNOW || condition == Condition.BLIZZARD, note.snow)
        }
    }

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
    fun the_split_unit_countries_keep_their_own_units_through_the_note() {
        val bahamas = Units.of(Locale("en", "BS"))
        val britain = Units.of(Locale.UK)
        assertEquals(WeatherNote.Wind(32, WindUnit.KMH, null), weatherNote(day(windKmh = 32.0), bahamas))
        assertEquals(WeatherNote.Wind(20, WindUnit.MPH, null), weatherNote(day(windKmh = 32.2), britain))
        assertEquals(TempUnit.F, homeWeather(showing(), today, bahamas)!!.tempUnit)
        assertEquals(TempUnit.C, homeWeather(showing(), today, britain)!!.tempUnit)
    }

    @Test
    fun countries_outside_the_two_sets_are_celsius_and_kmh() {
        for (country in listOf("CA", "MX", "FR", "AU", "JP", "IN", "BR", "ZA")) {
            assertEquals(country, Units(TempUnit.C, WindUnit.KMH), Units.of(Locale("", country)))
        }
    }
}
