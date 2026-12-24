package me.jhot.swiftcurrent.weather

import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone

class ForecastRowsTest {
    private val chicago = ZoneId.of("America/Chicago")
    private val us = Units(TempUnit.F, WindUnit.MPH)
    private val metric = Units(TempUnit.C, WindUnit.KMH)

    private fun at(date: String, hour: Int, minute: Int = 0): Instant =
        LocalDateTime.parse("${date}T00:00").withHour(hour).withMinute(minute).atZone(chicago).toInstant()

    private fun period(
        start: Instant,
        end: Instant,
        day: Boolean,
        tempC: Double = 20.0,
        condition: Condition = Condition.CLEAR_DAY,
        text: String? = null,
    ) = Period(start, end, day, tempC, condition, text, null, null, null)

    private fun forecast(vararg periods: Period) = Forecast(
        current = Current(Condition.CLEAR_DAY, 20.0, null),
        days = emptyList(),
        zone = chicago,
        fetchedAt = at("2026-12-16", 8),
        periods = periods.toList(),
    )

    private val dayToday = period(at("2026-12-16", 6), at("2026-12-16", 18), true)
    private val nightToday = period(at("2026-12-16", 18), at("2026-12-17", 6), false)
    private val dayTomorrow = period(at("2026-12-17", 6), at("2026-12-17", 18), true)
    private val nightTomorrow = period(at("2026-12-17", 18), at("2026-12-18", 6), false)

    // Labels

    @Test
    fun day_period_starting_today_is_today() {
        assertEquals(PeriodLabel.Today, periodLabel(dayToday, at("2026-12-16", 5), chicago))
        assertEquals(PeriodLabel.Today, periodLabel(dayToday, at("2026-12-16", 10), chicago))
    }

    @Test
    fun evening_night_period_is_tonight() {
        assertEquals(PeriodLabel.Tonight, periodLabel(nightToday, at("2026-12-16", 10), chicago))
        assertEquals(PeriodLabel.Tonight, periodLabel(nightToday, at("2026-12-16", 20), chicago))
    }

    @Test
    fun night_period_in_progress_after_midnight_is_overnight_even_though_it_started_yesterday() {
        assertEquals(PeriodLabel.Overnight, periodLabel(nightToday, at("2026-12-17", 2), chicago))
    }

    @Test
    fun night_period_in_progress_before_0600_is_overnight_and_after_is_not_shown_because_it_ended() {
        val f = forecast(nightToday, dayTomorrow)
        assertEquals(PeriodLabel.Overnight, periodLabel(nightToday, at("2026-12-17", 5, 59), chicago))
        assertEquals(listOf(nightToday.start, dayTomorrow.start), forecastRows(f, at("2026-12-17", 5, 59), us).map { it.period.start })
        assertEquals(listOf(dayTomorrow.start), forecastRows(f, at("2026-12-17", 6), us).map { it.period.start })
    }

    @Test
    fun later_periods_are_weekdays_with_night_flag() {
        val now = at("2026-12-16", 10)
        assertEquals(PeriodLabel.Weekday(DayOfWeek.THURSDAY, false), periodLabel(dayTomorrow, now, chicago))
        assertEquals(PeriodLabel.Weekday(DayOfWeek.THURSDAY, true), periodLabel(nightTomorrow, now, chicago))
    }

    @Test
    fun labels_use_the_forecast_zone_not_the_device_zone() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
            assertEquals(PeriodLabel.Today, periodLabel(dayToday, at("2026-12-16", 10), chicago))
            assertEquals(PeriodLabel.Tonight, periodLabel(nightToday, at("2026-12-16", 10), chicago))
            assertEquals(PeriodLabel.Weekday(DayOfWeek.THURSDAY, false), periodLabel(dayTomorrow, at("2026-12-16", 10), chicago))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    // Rows

    @Test
    fun title_temperature_is_converted_and_rounded_per_units() {
        val f = forecast(period(at("2026-12-16", 6), at("2026-12-16", 18), true, tempC = 20.0))
        val now = at("2026-12-16", 10)
        assertEquals(68, forecastRows(f, now, us).single().temp)
        assertEquals(TempUnit.F, forecastRows(f, now, us).single().tempUnit)
        assertEquals(20, forecastRows(f, now, metric).single().temp)
        assertEquals(TempUnit.C, forecastRows(f, now, metric).single().tempUnit)
    }

    @Test
    fun rows_skip_ended_periods() {
        val rows = forecastRows(forecast(dayToday, nightToday, dayTomorrow), at("2026-12-16", 18), us)
        assertEquals(listOf(nightToday.start, dayTomorrow.start), rows.map { it.period.start })
    }

    @Test
    fun row_keys_are_unique_and_stable() {
        val f = forecast(dayToday, nightToday, dayTomorrow, nightTomorrow)
        val keys = forecastRows(f, at("2026-12-16", 10), us).map { it.key }
        assertEquals(keys.toSet().size, keys.size)
        assertEquals(dayToday.start.toEpochMilli().toString(), keys.first())
        assertEquals(keys, forecastRows(f, at("2026-12-16", 11), us).map { it.key })
    }

    @Test
    fun glyph_comes_from_the_period_condition() {
        val f = forecast(period(at("2026-12-16", 6), at("2026-12-16", 18), true, condition = Condition.SNOW))
        val row = forecastRows(f, at("2026-12-16", 10), us).single()
        assertEquals(Condition.SNOW, row.condition)
        assertEquals(WeatherGlyph.SNOW, row.glyph)
    }

    @Test
    fun text_passes_through_and_null_stays_null() {
        val f = forecast(
            period(at("2026-12-16", 6), at("2026-12-16", 18), true, text = "Sunny."),
            period(at("2026-12-16", 18), at("2026-12-17", 6), false, text = null),
        )
        val rows = forecastRows(f, at("2026-12-16", 10), us)
        assertEquals("Sunny.", rows[0].text)
        assertNull(rows[1].text)
    }

    // Graph

    private fun series(start: Instant, hours: Int, base: Double = 0.0) = ForecastSeries(
        version = SERIES_VERSION,
        fetchedAt = start,
        start = start,
        temperatureC = List(hours) { base + it },
        feelsLikeC = List(hours) { base + it - 2 },
        windKmh = List(hours) { 16.09344 },
        gustKmh = List(hours) { 32.18688 },
        precipChancePercent = List(hours) { it },
        skyCoverPercent = List(hours) { 50 },
        humidityPercent = List(hours) { 60 },
    )

    @Test
    fun window_starts_now_for_the_period_in_progress() {
        val s = series(at("2026-12-16", 6), 48)
        val g = periodGraph(s, dayToday, at("2026-12-16", 10), metric)!!
        assertEquals(at("2026-12-16", 10), g.from)
        assertEquals(at("2026-12-16", 22), g.to)
        assertEquals(12, g.temperature.size)
        assertEquals(4.0, g.temperature.first()!!, 0.0001)
    }

    @Test
    fun a_nearly_over_period_still_shows_twelve_hours_and_marks_where_it_ends() {
        val g = periodGraph(series(at("2026-12-16", 6), 48), dayToday, at("2026-12-16", 17, 15), metric)!!
        assertEquals(at("2026-12-17", 5, 15), g.to)
        assertEquals(at("2026-12-16", 18), g.periodEnd)
        assertEquals(12, g.temperature.size)
    }

    @Test
    fun a_full_period_is_unchanged_and_has_no_end_mark() {
        val g = periodGraph(series(at("2026-12-16", 6), 48), dayToday, at("2026-12-16", 6), metric)!!
        assertEquals(at("2026-12-16", 18), g.to)
        assertNull(g.periodEnd)
    }

    @Test
    fun the_window_is_not_stretched_past_the_end_of_the_series() {
        // Covers 06:00 to 20:00, two hours past the period.
        val g = periodGraph(series(at("2026-12-16", 6), 14), dayToday, at("2026-12-16", 17), metric)!!
        assertEquals(at("2026-12-16", 20), g.to)
        assertEquals(at("2026-12-16", 18), g.periodEnd)
        val none = periodGraph(series(at("2026-12-16", 6), 12), dayToday, at("2026-12-16", 17), metric)!!
        assertEquals(at("2026-12-16", 18), none.to)
        assertNull(none.periodEnd)
    }

    @Test
    fun a_period_that_has_ended_has_no_graph() {
        assertNull(periodGraph(series(at("2026-12-16", 6), 48), dayToday, at("2026-12-16", 18), metric))
    }

    @Test
    fun values_are_converted_to_display_units() {
        val s = series(at("2026-12-16", 6), 48)
        val us = periodGraph(s, dayToday, at("2026-12-16", 6), us)!!
        assertEquals(32.0, us.temperature[0]!!, 0.0001)
        assertEquals(28.4, us.feelsLike[0]!!, 0.0001)
        assertEquals(10.0, us.wind[0]!!, 0.0001)
        assertEquals(20.0, us.gust[0]!!, 0.0001)
        assertEquals(TempUnit.F, us.tempUnit)
        assertEquals(WindUnit.MPH, us.windUnit)
        val metric = periodGraph(s, dayToday, at("2026-12-16", 6), metric)!!
        assertEquals(0.0, metric.temperature[0]!!, 0.0001)
        assertEquals(16.09344, metric.wind[0]!!, 0.0001)
        assertEquals(32.18688, metric.gust[0]!!, 0.0001)
    }

    @Test
    fun window_slices_the_series_by_hour_index() {
        val s = series(at("2026-12-16", 6), 48)
        val g = periodGraph(s, nightToday, at("2026-12-16", 10), metric)!!
        assertEquals(12, g.temperature.size)
        assertEquals(12.0, g.temperature.first()!!, 0.0001)
        assertEquals(12, g.precip.first())
        assertEquals(23.0, g.temperature.last()!!, 0.0001)
        assertEquals(12, g.sky.size)
        assertEquals(12, g.humidity.size)
    }

    @Test
    fun window_beyond_the_series_gives_null_values_not_a_crash() {
        val s = series(at("2026-12-16", 6), 14) // covers 06:00 to 20:00
        val g = periodGraph(s, nightToday, at("2026-12-16", 10), metric)!!
        assertEquals(12, g.temperature.size)
        assertNotNull(g.temperature[0])
        assertNotNull(g.temperature[1])
        assertNull(g.temperature[2])
        assertNull(g.precip.last())
        val before = periodGraph(series(at("2026-12-16", 12), 14), dayToday, at("2026-12-16", 6), metric)!!
        assertNull(before.temperature[0])
        assertNotNull(before.temperature[6])
    }

    @Test
    fun a_window_with_non_hour_aligned_now_and_end_has_exactly_ceil_hours_values() {
        val s = series(at("2026-12-16", 0), 48)
        val p = period(at("2026-12-16", 0), at("2026-12-16", 5, 30), true)
        val g = periodGraph(s, p, at("2026-12-16", 2, 30), metric)!!
        assertEquals(12, g.temperature.size)
        assertEquals(2.0, g.temperature.first()!!, 0.0001)
        assertEquals(listOf(12, 12, 12), listOf(g.feelsLike.size, g.wind.size, g.gust.size))
    }

    @Test
    fun a_tick_exactly_at_the_window_end_is_excluded() {
        assertEquals(listOf(at("2026-12-16", 6)), graphTicks(at("2026-12-16", 6), at("2026-12-16", 12), chicago))
    }

    @Test
    fun null_when_no_series_has_a_value_in_the_window() {
        val s = series(at("2026-12-16", 6), 4)
        assertNull(periodGraph(s, nightTomorrow, at("2026-12-16", 10), metric))
    }

    @Test
    fun graphTicks_are_wall_clock_0_6_12_18_in_zone_and_inside_the_window() {
        val ticks = graphTicks(at("2026-12-16", 10), at("2026-12-17", 7), chicago)
        assertEquals(listOf(at("2026-12-16", 12), at("2026-12-16", 18), at("2026-12-17", 0), at("2026-12-17", 6)), ticks)
    }

    @Test
    fun graphTicks_on_a_dst_change_day_use_real_instants() {
        fun hours(from: Instant, to: Instant) =
            graphTicks(from, to, chicago).map { ZonedDateTime.ofInstant(it, chicago).hour }
        // Spring forward 2026-03-08: 02:00 does not exist; 24h day becomes 23h.
        val springFrom = at("2026-03-08", 0)
        val springTo = at("2026-03-09", 0)
        assertEquals(23, java.time.Duration.between(springFrom, springTo).toHours())
        assertEquals(listOf(0, 6, 12, 18), hours(springFrom, springTo))
        assertEquals(
            ZonedDateTime.of(2026, 3, 8, 6, 0, 0, 0, chicago).toInstant(),
            graphTicks(springFrom, springTo, chicago)[1],
        )
        // Fall back 2026-11-01: 25h day.
        val fallFrom = at("2026-11-01", 0)
        val fallTo = at("2026-11-02", 0)
        assertEquals(25, java.time.Duration.between(fallFrom, fallTo).toHours())
        assertEquals(listOf(0, 6, 12, 18), hours(fallFrom, fallTo))
        assertEquals(
            ZonedDateTime.of(2026, 11, 1, 6, 0, 0, 0, chicago).toInstant(),
            graphTicks(fallFrom, fallTo, chicago)[1],
        )
    }

    private fun zoned(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Instant =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, chicago).toInstant()

    @Test
    fun a_night_across_spring_forward_is_overnight_from_its_effective_start() {
        // 2026-03-07 18:00 CST to 2026-03-08 06:00 CDT, 11 real hours; 02:xx does not exist that night.
        val night = period(zoned(2026, 3, 7, 18), zoned(2026, 3, 8, 6), false)
        assertEquals(PeriodLabel.Tonight, periodLabel(night, zoned(2026, 3, 7, 20), chicago))
        // 01:30 CST and 03:30 CDT are an hour apart in real time, both before 06:00 on the 8th.
        assertEquals(PeriodLabel.Overnight, periodLabel(night, zoned(2026, 3, 8, 1, 30), chicago))
        assertEquals(PeriodLabel.Overnight, periodLabel(night, zoned(2026, 3, 8, 3, 30), chicago))
        // The next night is a weekday label, by the day it starts on.
        val next = period(zoned(2026, 3, 8, 18), zoned(2026, 3, 9, 6), false)
        assertEquals(PeriodLabel.Weekday(java.time.DayOfWeek.SUNDAY, night = true), periodLabel(next, zoned(2026, 3, 7, 20), chicago))
        // The in-progress night counts from now: the row is still listed at 03:30 CDT, and gone at 06:00.
        val f = forecast(night, next)
        assertEquals(listOf(night.start, next.start), forecastRows(f, zoned(2026, 3, 8, 3, 30), us).map { it.period.start })
        assertEquals(listOf(next.start), forecastRows(f, zoned(2026, 3, 8, 6), us).map { it.period.start })
    }

    @Test
    fun graphTicks_over_the_skipped_hour_stay_inside_the_window_and_in_order() {
        // 01:00 CST to 03:00 CDT is one real hour; no tick falls in it, and nothing throws on the missing 02:xx.
        assertEquals(emptyList<Instant>(), graphTicks(zoned(2026, 3, 8, 1), zoned(2026, 3, 8, 3), chicago))
        val from = zoned(2026, 3, 7, 23)
        val to = zoned(2026, 3, 8, 13)
        val ticks = graphTicks(from, to, chicago)
        assertEquals(listOf(zoned(2026, 3, 8, 0), zoned(2026, 3, 8, 6), zoned(2026, 3, 8, 12)), ticks)
        assertEquals(ticks.sorted(), ticks)
        assertEquals(true, ticks.all { it >= from && it < to })
    }
}
