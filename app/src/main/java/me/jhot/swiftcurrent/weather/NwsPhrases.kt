package me.jhot.swiftcurrent.weather

private class PhraseRow(
    val pattern: Regex,
    val condition: (Boolean) -> Condition,
)

private fun row(phrase: String, condition: (Boolean) -> Condition) =
    PhraseRow(Regex("\\b(?:$phrase)\\b", RegexOption.IGNORE_CASE), condition)

private fun always(condition: Condition): (Boolean) -> Condition = { condition }

// Order matters: specific weather wins over the words it contains, e.g. "freezing rain" over "rain".
private val PHRASE_ROWS = listOf(
    row("freezing rain", always(Condition.FREEZING_RAIN)),
    row("thunderstorms?", always(Condition.THUNDERSTORM)),
    row("blizzards?", always(Condition.BLIZZARD)),
    row("blowing snow", always(Condition.BLOWING_SNOW)),
    row("sleet|wintry mix", always(Condition.SLEET)),
    row("hail", always(Condition.HAIL)),
    row("snow", always(Condition.SNOW)),
    row("freezing drizzle", always(Condition.FREEZING_RAIN)),
    row("drizzle", always(Condition.DRIZZLE)),
    row("rain showers|showers", always(Condition.SHOWERS)),
    row("rain", always(Condition.RAIN)),
    row("smoke", always(Condition.SMOKE)),
    row("dust|sand", always(Condition.DUST)),
    row("haze", always(Condition.HAZE)),
    row("fog", always(Condition.FOG)),
    row("tornado", always(Condition.TORNADO)),
    row("windy|breezy|gusty", always(Condition.WIND)),
    row("hot", always(Condition.HOT)),
    row("cold", always(Condition.COLD)),
    row("mostly sunny|partly sunny", always(Condition.PARTLY_CLOUDY_DAY)),
    row("sunny") { day -> if (day) Condition.CLEAR_DAY else Condition.CLEAR_NIGHT },
    row("mostly clear|partly cloudy") { day -> if (day) Condition.PARTLY_CLOUDY_DAY else Condition.PARTLY_CLOUDY_NIGHT },
    row("clear") { day -> if (day) Condition.CLEAR_DAY else Condition.CLEAR_NIGHT },
    row("mostly cloudy|cloudy", always(Condition.CLOUDY)),
)

fun conditionOf(shortForecast: String, isDaytime: Boolean): Condition {
    val match = PHRASE_ROWS.firstOrNull { it.pattern.containsMatchIn(shortForecast) }
    return match?.condition?.invoke(isDaytime) ?: Condition.CLOUDY
}
