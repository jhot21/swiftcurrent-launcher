@file:UseSerializers(InstantIsoSerializer::class)

package me.jhot.swiftcurrent.weather

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

const val SERIES_VERSION = 1

private const val MAX_HOURS = 192

@Serializable
data class ForecastSeries(
    val version: Int,
    val fetchedAt: Instant,
    val start: Instant,
    val temperatureC: List<Double?>,
    val feelsLikeC: List<Double?>,
    val windKmh: List<Double?>,
    val gustKmh: List<Double?>,
    val precipChancePercent: List<Int?>,
    val skyCoverPercent: List<Int?>,
    val humidityPercent: List<Int?>,
)

internal fun Gridpoint.series(periods: List<Period>, fetchedAt: Instant): ForecastSeries? {
    if (periods.isEmpty()) return null
    val start = periods.first().start.truncatedTo(ChronoUnit.HOURS)
    val span = Duration.between(start, periods.last().end)
    val hours = span.seconds / 3600 + if (span.seconds % 3600 != 0L || span.nano != 0) 1 else 0
    val count = minOf(MAX_HOURS.toLong(), maxOf(0L, hours)).toInt()
    val hourStarts = List(count) { start.plus(Duration.ofHours(it.toLong())) }

    fun sample(series: List<GridInterval<Double>>): List<Double?> =
        hourStarts.map { t -> series.firstOrNull { it.start <= t && t < it.end }?.value }

    fun tenths(series: List<GridInterval<Double>>) = sample(series).map { it?.let { v -> (v * 10).roundToInt() / 10.0 } }

    fun whole(series: List<GridInterval<Double>>) = sample(series).map { it?.roundToInt() }

    return ForecastSeries(
        version = SERIES_VERSION,
        fetchedAt = fetchedAt,
        start = start,
        temperatureC = tenths(temperature),
        feelsLikeC = tenths(apparentTemperature),
        windKmh = tenths(windSpeed),
        gustKmh = tenths(windGust),
        precipChancePercent = whole(precipChance),
        skyCoverPercent = whole(skyCover),
        humidityPercent = whole(relativeHumidity),
    )
}
