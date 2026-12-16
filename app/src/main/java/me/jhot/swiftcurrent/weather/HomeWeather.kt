package me.jhot.swiftcurrent.weather

import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import me.jhot.swiftcurrent.ui.design.glyph
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

private const val KMH_PER_MPH = 1.609344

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

/** The wind as Home draws it: the speed in the locale's unit and, when known, the way it blows toward. */
data class HomeWind(val speed: Int, val unit: WindUnit, val toDegrees: Double?)

data class HomeWeather(
    val glyph: WeatherGlyph,
    val temp: Int,
    val tempUnit: TempUnit,
    val wind: HomeWind?,
    val stale: Boolean,
)

/**
 * Current conditions for Home. The direction comes from today's forecast (the observation has none), so a
 * forecast without today only loses the arrow.
 */
fun homeWeather(state: WeatherState.Showing, today: LocalDate, units: Units): HomeWeather {
    val current = state.forecast.current
    val day = state.forecast.days.firstOrNull { it.date == today }
    return HomeWeather(
        glyph = current.condition.glyph(),
        temp = temperature(current.temperatureC, units.temp),
        tempUnit = units.temp,
        wind = current.windKmh?.let { homeWind(it, day?.windFromDegrees, units) },
        stale = state.stale,
    )
}

private fun homeWind(windKmh: Double, fromDegrees: Double?, units: Units): HomeWind {
    val speed = when (units.wind) {
        WindUnit.MPH -> (windKmh / KMH_PER_MPH).roundToInt()
        WindUnit.KMH -> windKmh.roundToInt()
    }
    val toDegrees = fromDegrees?.let { ((it + 180.0) % 360.0 + 360.0) % 360.0 }
    return HomeWind(speed, units.wind, toDegrees)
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
