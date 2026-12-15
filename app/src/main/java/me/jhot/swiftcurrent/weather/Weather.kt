package me.jhot.swiftcurrent.weather

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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

data class Current(val condition: Condition, val temperatureC: Double, val windKmh: Double?)

data class Day(
    val date: LocalDate,
    val highC: Double?,
    val lowC: Double?,
    val condition: Condition,
    val windKmh: Double?,
    val precipChancePercent: Int?,
)

data class Forecast(val current: Current, val days: List<Day>, val zone: ZoneId, val fetchedAt: Instant)

sealed interface WeatherResult {
    data class Available(val forecast: Forecast) : WeatherResult

    data object OutOfCoverage : WeatherResult

    data object Unavailable : WeatherResult
}

interface WeatherProvider {
    val id: String

    suspend fun forecast(lat: Double, lon: Double): WeatherResult
}
