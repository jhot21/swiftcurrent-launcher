package me.jhot.swiftcurrent.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

internal class GridInterval<T>(val start: Instant, val end: Instant, val value: T)

internal class GridWeather(val weather: String?, val attributes: List<String>)

private val SKY_CONDITIONS = setOf(
    Condition.CLEAR_DAY,
    Condition.CLEAR_NIGHT,
    Condition.PARTLY_CLOUDY_DAY,
    Condition.PARTLY_CLOUDY_NIGHT,
    Condition.CLOUDY,
)

class Gridpoint internal constructor(
    internal val weather: List<GridInterval<List<GridWeather>>>,
    internal val windSpeed: List<GridInterval<Double>>,
    internal val windGust: List<GridInterval<Double>>,
    internal val heatIndex: List<GridInterval<Double>>,
    internal val windChill: List<GridInterval<Double>>,
    internal val temperature: List<GridInterval<Double>> = emptyList(),
    internal val apparentTemperature: List<GridInterval<Double>> = emptyList(),
    internal val skyCover: List<GridInterval<Double>> = emptyList(),
    internal val relativeHumidity: List<GridInterval<Double>> = emptyList(),
    internal val precipChance: List<GridInterval<Double>> = emptyList(),
)

fun parseGridpoint(json: String): Gridpoint? {
    return try {
        val root = Json.parseToJsonElement(json) as? JsonObject ?: return null
        val properties = root["properties"] as? JsonObject ?: return null
        Gridpoint(
            weather = properties.weatherSeries(),
            windSpeed = properties.numberSeries("windSpeed", "wmoUnit:km_h-1"),
            windGust = properties.numberSeries("windGust", "wmoUnit:km_h-1"),
            heatIndex = properties.numberSeries("heatIndex", "wmoUnit:degC"),
            windChill = properties.numberSeries("windChill", "wmoUnit:degC"),
            temperature = properties.numberSeries("temperature", "wmoUnit:degC"),
            apparentTemperature = properties.numberSeries("apparentTemperature", "wmoUnit:degC"),
            skyCover = properties.numberSeries("skyCover", "wmoUnit:percent"),
            relativeHumidity = properties.numberSeries("relativeHumidity", "wmoUnit:percent"),
            precipChance = properties.numberSeries("probabilityOfPrecipitation", "wmoUnit:percent"),
        )
    } catch (_: Exception) {
        null
    }
}

private fun JsonObject.weatherSeries(): List<GridInterval<List<GridWeather>>> {
    val series = this["weather"] as? JsonObject ?: return emptyList()
    val values = series["values"] as? JsonArray ?: return emptyList()
    return values.mapNotNull { element ->
        val entry = element as? JsonObject ?: return@mapNotNull null
        val (start, end) = parseValidTime(entry.stringOrNull("validTime") ?: return@mapNotNull null)
            ?: return@mapNotNull null
        val items = entry["value"] as? JsonArray ?: JsonArray(emptyList())
        val parsed = items.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val attributes = (obj["attributes"] as? JsonArray)
                ?.mapNotNull { attr -> (attr as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content }
                ?: emptyList()
            GridWeather(obj.stringOrNull("weather"), attributes)
        }
        GridInterval(start, end, parsed)
    }
}

private fun JsonObject.numberSeries(name: String, expectedUom: String): List<GridInterval<Double>> {
    val series = this[name] as? JsonObject ?: return emptyList()
    if (series.stringOrNull("uom") != expectedUom) return emptyList()
    val values = series["values"] as? JsonArray ?: return emptyList()
    return values.mapNotNull { element ->
        val entry = element as? JsonObject ?: return@mapNotNull null
        val (start, end) = parseValidTime(entry.stringOrNull("validTime") ?: return@mapNotNull null)
            ?: return@mapNotNull null
        val value = entry.stringOrNull("value")?.toDoubleOrNull() ?: return@mapNotNull null
        GridInterval(start, end, value)
    }
}

private fun JsonObject.stringOrNull(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private fun parseValidTime(raw: String): Pair<Instant, Instant>? {
    val parts = raw.split("/")
    if (parts.size != 2) return null
    val start = parseInstant(parts[0]) ?: return null
    val end = if (parts[1].startsWith("P")) {
        try {
            start.plus(Duration.parse(parts[1]))
        } catch (_: Exception) {
            return null
        }
    } else {
        parseInstant(parts[1]) ?: return null
    }
    return start to end
}

private fun parseInstant(text: String): Instant? = try {
    OffsetDateTime.parse(text).toInstant()
} catch (_: Exception) {
    null
}

/**
 * [base] with what the grid adds between [from] and [to]. Cold is judged from [coldFrom] on, so a frosty hour already
 * gone does not label what is left of a mild day.
 */
fun Gridpoint.upgrade(base: Condition, from: Instant, to: Instant, coldFrom: Instant = from): Condition {
    val maxWind = windSpeed.maxValueIn(from, to)
    val maxGust = windGust.maxValueIn(from, to)
    val maxHeat = heatIndex.maxValueIn(from, to)
    val cold = windChill.coldChill(maxOf(from, coldFrom), to)

    val candidate = weatherCandidate(from, to, windGust)
    val upgraded = if (candidate != null && replaces(base, candidate)) candidate else base
    val feelsLike = if (maxHeat != null && maxHeat >= HOT_HEAT_INDEX_C) maxHeat else cold
    return deriveSpecials(upgraded, feelsLike, maxWind, maxGust)
}

private fun List<GridInterval<Double>>.maxValueIn(from: Instant, to: Instant): Double? =
    filter { it.overlaps(from, to) }.maxOfOrNull { it.value }

/**
 * The lowest wind chill, if it is at cold level for at least half of [from] to [to]; one bitter hour does not make a
 * day cold. Measured against the whole window: the grid leaves out hours too mild to have a wind chill.
 */
private fun List<GridInterval<Double>>.coldChill(from: Instant, to: Instant): Double? {
    val cold = filter { it.value <= COLD_WIND_CHILL_C && it.overlaps(from, to) }
    val coldMillis = cold.sumOf { Duration.between(maxOf(it.start, from), minOf(it.end, to)).toMillis() }
    if (coldMillis * 2 < Duration.between(from, to).toMillis()) return null
    return cold.minOfOrNull { it.value }
}

private fun GridInterval<*>.overlaps(from: Instant, to: Instant): Boolean = start < to && end > from

private fun GridInterval<*>.overlaps(other: GridInterval<*>): Boolean = start < other.end && end > other.start

private fun Gridpoint.weatherCandidate(
    from: Instant,
    to: Instant,
    windGust: List<GridInterval<Double>>,
): Condition? {
    val windowWeather = weather.filter { it.overlaps(from, to) }
    val entries = windowWeather.flatMap { it.value }
    if (entries.any { "tornadoes" in it.attributes }) return Condition.TORNADO
    val mapped = entries.mapNotNull { entry -> entry.weather?.let(::conditionForCode) }
    val blowingSnow = windowWeather.filter { interval -> interval.value.any { it.weather == "blowing_snow" } }
    val highGust = windGust.filter { it.value >= WIND_GUST_KMH && it.overlaps(from, to) }
    if (blowingSnow.any { snow ->
            highGust.any { gust ->
                maxOf(snow.start, gust.start, from) < minOf(snow.end, gust.end, to)
            }
        }
    ) {
        return Condition.BLIZZARD
    }
    return mapped.maxByOrNull(::priority)
}

private fun conditionForCode(code: String): Condition? = when (code) {
    "smoke" -> Condition.SMOKE
    "haze" -> Condition.HAZE
    "blowing_dust", "blowing_sand" -> Condition.DUST
    "blowing_snow" -> Condition.BLOWING_SNOW
    "thunderstorms" -> Condition.THUNDERSTORM
    "freezing_rain", "freezing_drizzle" -> Condition.FREEZING_RAIN
    "sleet" -> Condition.SLEET
    "snow", "snow_showers" -> Condition.SNOW
    "hail" -> Condition.HAIL
    "rain_showers" -> Condition.SHOWERS
    "rain" -> Condition.RAIN
    "drizzle" -> Condition.DRIZZLE
    "fog", "freezing_fog", "ice_fog" -> Condition.FOG
    else -> null
}

private fun replaces(base: Condition, candidate: Condition): Boolean = when (candidate) {
    Condition.SMOKE, Condition.DUST, Condition.HAZE -> base in SKY_CONDITIONS || base == Condition.FOG
    Condition.BLOWING_SNOW ->
        base in SKY_CONDITIONS || base == Condition.FOG || base == Condition.SNOW || priority(candidate) > priority(base)
    else -> priority(candidate) > priority(base)
}

private fun priority(condition: Condition): Int = when (condition) {
    Condition.TORNADO -> 100
    Condition.BLIZZARD -> 90
    Condition.THUNDERSTORM -> 80
    Condition.FREEZING_RAIN, Condition.SLEET -> 70
    Condition.SNOW, Condition.BLOWING_SNOW -> 60
    Condition.HAIL, Condition.SHOWERS, Condition.RAIN, Condition.DRIZZLE -> 50
    Condition.SMOKE -> 40
    Condition.DUST -> 30
    Condition.HAZE -> 20
    Condition.FOG -> 10
    else -> 0
}
