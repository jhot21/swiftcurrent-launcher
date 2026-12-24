package me.jhot.swiftcurrent.weather

import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import me.jhot.swiftcurrent.ui.design.glyph
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.floor
import kotlin.math.roundToInt

private const val KMH_PER_MPH = 1.609344
private const val MILLIS_PER_HOUR = 3_600_000L
private val NIGHT_ENDS = LocalTime.of(6, 0)
private val TICK_HOURS = listOf(0, 6, 12, 18)

sealed interface PeriodLabel {
    data object Today : PeriodLabel

    data object Tonight : PeriodLabel

    data object Overnight : PeriodLabel

    data class Weekday(val day: DayOfWeek, val night: Boolean) : PeriodLabel
}

data class ForecastRow(
    val key: String,
    val label: PeriodLabel,
    val isDaytime: Boolean,
    val temp: Int,
    val tempUnit: TempUnit,
    val condition: Condition,
    val glyph: WeatherGlyph,
    val text: String?,
    val period: Period,
)

/**
 * A period in progress counts from [now], so a night that began yesterday evening reads as Overnight rather than
 * as yesterday's weekday. Later periods name the weekday they start on.
 */
fun periodLabel(period: Period, now: Instant, zone: ZoneId): PeriodLabel {
    val effective = maxOf(period.start, now).atZone(zone)
    val today = now.atZone(zone).toLocalDate()
    return when {
        effective.toLocalDate() != today -> weekday(period, zone)
        period.isDaytime -> PeriodLabel.Today
        effective.toLocalTime() < NIGHT_ENDS -> PeriodLabel.Overnight
        else -> PeriodLabel.Tonight
    }
}

private fun weekday(period: Period, zone: ZoneId) =
    PeriodLabel.Weekday(period.start.atZone(zone).dayOfWeek, night = !period.isDaytime)

fun forecastRows(forecast: Forecast, now: Instant, units: Units): List<ForecastRow> =
    forecast.periods.filter { it.end > now }.map { period ->
        ForecastRow(
            key = period.start.toEpochMilli().toString(),
            label = periodLabel(period, now, forecast.zone),
            isDaytime = period.isDaytime,
            temp = displayTemp(period.temperatureC, units.temp).roundToInt(),
            tempUnit = units.temp,
            condition = period.condition,
            glyph = period.condition.glyph(),
            text = period.text,
            period = period,
        )
    }

/** One value per hour from [from]; a hour the series does not cover is null. */
class PeriodGraph(
    val from: Instant,
    val to: Instant,
    val temperature: List<Double?>,
    val feelsLike: List<Double?>,
    val wind: List<Double?>,
    val gust: List<Double?>,
    val precip: List<Int?>,
    val sky: List<Int?>,
    val humidity: List<Int?>,
    val tempUnit: TempUnit,
    val windUnit: WindUnit,
    /** Where the period ends, when the window runs on past it. */
    val periodEnd: Instant? = null,
)

/** The least a graph covers, the length of a whole day or night, so a period nearly over does not shrink to a dot. */
private val MIN_WINDOW = Duration.ofHours(12)

fun periodGraph(series: ForecastSeries, period: Period, now: Instant, units: Units): PeriodGraph? {
    val from = maxOf(period.start, now)
    if (from >= period.end) return null
    // Only as far as the series goes: past it there is nothing to draw.
    val seriesEnd = series.start.plus(Duration.ofHours(series.temperatureC.size.toLong()))
    val to = maxOf(period.end, minOf(from.plus(MIN_WINDOW), seriesEnd))
    val spanMillis = Duration.between(from, to).toMillis()
    val count = ((spanMillis + MILLIS_PER_HOUR - 1) / MILLIS_PER_HOUR).toInt()
    val indexes = List(count) { n ->
        val sample = from.plus(Duration.ofHours(n.toLong()))
        floor((sample.toEpochMilli() - series.start.toEpochMilli()).toDouble() / MILLIS_PER_HOUR).toInt()
    }

    fun <T> slice(values: List<T?>): List<T?> = indexes.map { values.getOrNull(it) }

    val graph = PeriodGraph(
        from = from,
        to = to,
        temperature = slice(series.temperatureC).map { it?.let { c -> displayTemp(c, units.temp) } },
        feelsLike = slice(series.feelsLikeC).map { it?.let { c -> displayTemp(c, units.temp) } },
        wind = slice(series.windKmh).map { it?.let { k -> displayWind(k, units.wind) } },
        gust = slice(series.gustKmh).map { it?.let { k -> displayWind(k, units.wind) } },
        precip = slice(series.precipChancePercent),
        sky = slice(series.skyCoverPercent),
        humidity = slice(series.humidityPercent),
        tempUnit = units.temp,
        windUnit = units.wind,
        periodEnd = period.end.takeIf { to > it },
    )
    val any = listOf(graph.temperature, graph.feelsLike, graph.wind, graph.gust, graph.precip, graph.sky, graph.humidity)
        .any { list -> list.any { it != null } }
    return graph.takeIf { any }
}

/** Wall-clock 00, 06, 12 and 18 in [zone] inside the half-open window, so DST days keep their real instants. */
fun graphTicks(from: Instant, to: Instant, zone: ZoneId): List<Instant> {
    val first = from.atZone(zone).toLocalDate()
    val last = to.atZone(zone).toLocalDate()
    return generateSequence(first) { it.plusDays(1) }
        .takeWhile { !it.isAfter(last) }
        .flatMap { date -> TICK_HOURS.map { ZonedDateTime.of(date, LocalTime.of(it, 0), zone).toInstant() } }
        .filter { it >= from && it < to }
        .toList()
}

private fun displayTemp(celsius: Double, unit: TempUnit): Double = when (unit) {
    TempUnit.C -> celsius
    TempUnit.F -> celsius * 9.0 / 5.0 + 32.0
}

private fun displayWind(kmh: Double, unit: WindUnit): Double = when (unit) {
    WindUnit.MPH -> kmh / KMH_PER_MPH
    WindUnit.KMH -> kmh
}
