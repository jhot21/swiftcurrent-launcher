package me.jhot.swiftcurrent.weather

import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import me.jhot.swiftcurrent.ui.design.glyph
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

const val NOTE_PRECIP_CHANCE_PERCENT = 40
const val NOTE_WIND_MPH = 15

private const val KMH_PER_MPH = 1.609344
private const val NOTE_WIND_KMH = NOTE_WIND_MPH * KMH_PER_MPH

private val FAHRENHEIT_COUNTRIES = setOf("US", "PR", "GU", "VI", "AS", "MP", "BS", "BZ", "KY", "PW", "LR")
private val MPH_COUNTRIES = setOf("US", "GB", "PR", "GU", "VI", "AS", "MP", "LR")

enum class TempUnit { C, F }

enum class WindUnit { MPH, KMH }

data class Units(val temp: TempUnit, val wind: WindUnit) {
    companion object {
        fun of(locale: Locale): Units {
            val country = locale.country.uppercase(Locale.ROOT)
            return Units(
                temp = if (country in FAHRENHEIT_COUNTRIES) TempUnit.F else TempUnit.C,
                wind = if (country in MPH_COUNTRIES) WindUnit.MPH else WindUnit.KMH,
            )
        }
    }
}

sealed interface WeatherNote {
    data class Precip(val percent: Int, val snow: Boolean) : WeatherNote

    data class Wind(val speed: Int, val unit: WindUnit, val toDegrees: Double?) : WeatherNote
}

data class HomeWeather(
    val glyph: WeatherGlyph,
    val high: Int?,
    val low: Int?,
    val tempUnit: TempUnit,
    val note: WeatherNote?,
    val stale: Boolean,
)

fun homeWeather(state: WeatherState.Showing, today: LocalDate, units: Units): HomeWeather? {
    val day = state.forecast.days.firstOrNull { it.date == today } ?: return null
    return HomeWeather(
        glyph = state.forecast.current.condition.glyph(),
        high = day.highC?.let { temperature(it, units.temp) },
        low = day.lowC?.let { temperature(it, units.temp) },
        tempUnit = units.temp,
        note = weatherNote(day, units),
        stale = state.stale,
    )
}

fun weatherNote(day: Day, units: Units): WeatherNote? {
    val precip = day.precipChancePercent
    if (precip != null && precip >= NOTE_PRECIP_CHANCE_PERCENT) {
        val snow = day.condition == Condition.SNOW || day.condition == Condition.BLIZZARD
        return WeatherNote.Precip(precip, snow)
    }
    val windKmh = day.windKmh ?: return null
    if (windKmh < NOTE_WIND_KMH) return null
    val speed = when (units.wind) {
        WindUnit.MPH -> (windKmh / KMH_PER_MPH).roundToInt()
        WindUnit.KMH -> windKmh.roundToInt()
    }
    val toDegrees = day.windFromDegrees?.let { ((it + 180.0) % 360.0 + 360.0) % 360.0 }
    return WeatherNote.Wind(speed, units.wind, toDegrees)
}

fun windArrow(toDegrees: Double): Char {
    val sectors = charArrayOf('↑', '↗', '→', '↘', '↓', '↙', '←', '↖')
    val normalized = ((toDegrees % 360.0) + 360.0) % 360.0
    val index = (((normalized + 22.5) / 45.0).toInt()) % 8
    return sectors[index]
}

private fun temperature(celsius: Double, unit: TempUnit): Int = when (unit) {
    TempUnit.C -> celsius.roundToInt()
    TempUnit.F -> (celsius * 9.0 / 5.0 + 32.0).roundToInt()
}
