@file:UseSerializers(InstantIsoSerializer::class, LocalDateIsoSerializer::class, ZoneIdIsoSerializer::class)

package me.jhot.swiftcurrent.weather

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
enum class Condition {
    CLEAR_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY_DAY,
    PARTLY_CLOUDY_NIGHT,
    CLOUDY,
    FOG,
    HAZE,
    SMOKE,
    DUST,
    DRIZZLE,
    RAIN,
    SHOWERS,
    THUNDERSTORM,
    HAIL,
    FREEZING_RAIN,
    SLEET,
    SNOW,
    BLOWING_SNOW,
    BLIZZARD,
    WIND,
    HOT,
    COLD,
    TORNADO,
}

@Serializable
data class Current(val condition: Condition, val temperatureC: Double, val windKmh: Double?)

@Serializable
data class Day(
    val date: LocalDate,
    val highC: Double?,
    val lowC: Double?,
    val condition: Condition,
    val windKmh: Double?,
    val precipChancePercent: Int?,
    val windFromDegrees: Double? = null,
)

@Serializable
data class Period(
    val start: Instant,
    val end: Instant,
    val isDaytime: Boolean,
    val temperatureC: Double,
    val condition: Condition,
    val text: String?,
    val precipChancePercent: Int?,
    val windKmh: Double?,
    val windFromDegrees: Double?,
)

@Serializable
data class Forecast(
    val current: Current,
    val days: List<Day>,
    val zone: ZoneId,
    val fetchedAt: Instant,
    val periods: List<Period> = emptyList(),
)

sealed interface WeatherResult {
    data class Available(val forecast: Forecast, val series: ForecastSeries? = null) : WeatherResult

    data object OutOfCoverage : WeatherResult

    data object Unavailable : WeatherResult
}

interface WeatherProvider {
    val id: String

    suspend fun forecast(lat: Double, lon: Double): WeatherResult
}
