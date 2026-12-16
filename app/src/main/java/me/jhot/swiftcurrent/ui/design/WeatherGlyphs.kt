package me.jhot.swiftcurrent.ui.design

import me.jhot.swiftcurrent.weather.Condition

/**
 * The weather marks we draw. Fewer than [Condition]s on purpose: a glyph has to read at the agenda's date-line
 * size, where drizzle and rain, or sleet and snow, cannot be told apart anyway.
 */
enum class WeatherGlyph {
    CLEAR_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY_DAY,
    PARTLY_CLOUDY_NIGHT,
    CLOUDY,
    FOG,
    SMOKE,
    RAIN,
    SHOWERS,
    THUNDERSTORM,
    SNOW,
    BLIZZARD,
    WIND,
    HOT,
    COLD,
}

/** No `else`: a new [Condition] fails the build here until someone decides what it looks like. */
fun Condition.glyph(): WeatherGlyph = when (this) {
    Condition.CLEAR_DAY -> WeatherGlyph.CLEAR_DAY
    Condition.CLEAR_NIGHT -> WeatherGlyph.CLEAR_NIGHT
    Condition.PARTLY_CLOUDY_DAY -> WeatherGlyph.PARTLY_CLOUDY_DAY
    Condition.PARTLY_CLOUDY_NIGHT -> WeatherGlyph.PARTLY_CLOUDY_NIGHT
    Condition.CLOUDY -> WeatherGlyph.CLOUDY
    Condition.FOG -> WeatherGlyph.FOG
    Condition.HAZE, Condition.SMOKE, Condition.DUST -> WeatherGlyph.SMOKE
    Condition.DRIZZLE, Condition.RAIN -> WeatherGlyph.RAIN
    Condition.SHOWERS -> WeatherGlyph.SHOWERS
    Condition.THUNDERSTORM, Condition.HAIL -> WeatherGlyph.THUNDERSTORM
    Condition.SNOW, Condition.SLEET, Condition.FREEZING_RAIN -> WeatherGlyph.SNOW
    Condition.BLIZZARD, Condition.BLOWING_SNOW -> WeatherGlyph.BLIZZARD
    Condition.WIND, Condition.TORNADO -> WeatherGlyph.WIND
    Condition.HOT -> WeatherGlyph.HOT
    Condition.COLD -> WeatherGlyph.COLD
}
