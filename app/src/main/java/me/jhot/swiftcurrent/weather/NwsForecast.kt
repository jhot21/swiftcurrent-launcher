package me.jhot.swiftcurrent.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

private const val KMH_PER_MPH = 1.609344
private val NUMBER = Regex("\\d+(?:\\.\\d+)?")

data class NwsPeriod(
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val isDaytime: Boolean,
    val temperatureC: Double,
    val windKmh: Double?,
    val precipChancePercent: Int?,
    val shortForecast: String,
    val windFromDegrees: Double?,
    val text: String? = null,
)

fun parsePeriods(json: String): List<NwsPeriod>? = try {
    val periods = Json.parseToJsonElement(json).jsonObject["properties"]
        ?.jsonObject?.get("periods") as? JsonArray
        ?: return null
    periods.map { parsePeriod(it.jsonObject) }
} catch (_: Exception) {
    null
}

private fun parsePeriod(period: JsonObject): NwsPeriod {
    val start = OffsetDateTime.parse(period.string("startTime")).toZonedDateTime()
    val end = OffsetDateTime.parse(period.string("endTime")).toZonedDateTime()
    val isDaytime = period.string("isDaytime").toBooleanStrict()
    val rawTemperature = period.string("temperature").toDouble()
    val temperatureC = when (period.string("temperatureUnit")) {
        "F" -> (rawTemperature - 32.0) * 5.0 / 9.0
        "C" -> rawTemperature
        else -> throw IllegalArgumentException("Unknown temperature unit")
    }
    val windKmh = period.stringOrNull("windSpeed")?.let(::parseWindKmh)
    val windFromDegrees = period.stringOrNull("windDirection")?.let(::compassToDegrees)
    val precip = (period["probabilityOfPrecipitation"] as? JsonObject)
        ?.get("value")?.takeIf { it !is JsonNull }?.jsonPrimitive()?.content?.toInt()
    return NwsPeriod(
        start = start,
        end = end,
        isDaytime = isDaytime,
        temperatureC = temperatureC,
        windKmh = windKmh,
        precipChancePercent = precip,
        shortForecast = period.string("shortForecast"),
        windFromDegrees = windFromDegrees,
        text = period.stringOrNull("detailedForecast")?.takeIf { it.isNotBlank() },
    )
}

private fun JsonObject.string(key: String): String = (get(key) as JsonPrimitive).content

private fun JsonObject.stringOrNull(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private fun JsonElement.jsonPrimitive(): JsonPrimitive = this as JsonPrimitive

fun parseWindKmh(text: String): Double? {
    val largest = NUMBER.findAll(text).mapNotNull { it.value.toDoubleOrNull() }.maxOrNull() ?: return null
    return largest * KMH_PER_MPH
}

private val COMPASS_DEGREES = mapOf(
    "N" to 0.0,
    "NNE" to 22.5,
    "NE" to 45.0,
    "ENE" to 67.5,
    "E" to 90.0,
    "ESE" to 112.5,
    "SE" to 135.0,
    "SSE" to 157.5,
    "S" to 180.0,
    "SSW" to 202.5,
    "SW" to 225.0,
    "WSW" to 247.5,
    "W" to 270.0,
    "WNW" to 292.5,
    "NW" to 315.0,
    "NNW" to 337.5,
)

fun compassToDegrees(text: String): Double? = COMPASS_DEGREES[text]

fun reduceDays(periods: List<NwsPeriod>, zone: ZoneId): List<Day> =
    periods.groupBy { it.start.withZoneSameInstant(zone).toLocalDate() }
        .toSortedMap()
        .map { (date, group) ->
            val day = group.firstOrNull { it.isDaytime }
            val night = group.firstOrNull { !it.isDaytime }
            val primary = day ?: night
            Day(
                date = date,
                highC = day?.temperatureC,
                lowC = night?.temperatureC,
                condition = primary?.let { conditionOf(it.shortForecast, it.isDaytime) } ?: Condition.CLOUDY,
                windKmh = primary?.windKmh,
                precipChancePercent = primary?.precipChancePercent,
                windFromDegrees = primary?.windFromDegrees,
            )
        }

fun toPeriods(periods: List<NwsPeriod>, now: Instant): List<Period> =
    periods.filter { it.end.toInstant() > now }.map {
        Period(
            start = it.start.toInstant(),
            end = it.end.toInstant(),
            isDaytime = it.isDaytime,
            temperatureC = it.temperatureC,
            condition = conditionOf(it.shortForecast, it.isDaytime),
            text = it.text,
            precipChancePercent = it.precipChancePercent,
            windKmh = it.windKmh,
            windFromDegrees = it.windFromDegrees,
        )
    }

fun currentFrom(hourly: List<NwsPeriod>, now: Instant): NwsPeriod? = hourly.firstOrNull { period ->
    val start = period.start.toInstant()
    val end = period.end.toInstant()
    !now.isBefore(start) && now.isBefore(end)
}
