package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private const val WEATHER_ORIGIN = "https://api.weather.gov/"
private val POINTS_MAX_AGE: Duration = Duration.ofDays(7)

private data class Points(
    val forecastUrl: String,
    val hourlyUrl: String,
    val gridpointUrl: String?,
    val zone: ZoneId,
)

private data class CachedPoints(val points: Points, val fetchedAt: Instant)

private sealed interface PointsLookup {
    data class Found(val points: Points) : PointsLookup
    data object OutOfCoverage : PointsLookup
    data object Unavailable : PointsLookup
}

class NwsProvider(
    private val http: WeatherHttp,
    private val clock: Clock = Clock.systemUTC(),
) : WeatherProvider {
    override val id = "nws"

    private val mutex = Mutex()
    private val pointsCache = mutableMapOf<String, CachedPoints>()

    override suspend fun forecast(lat: Double, lon: Double): WeatherResult {
        val latitude = String.format(Locale.ROOT, "%.2f", lat)
        val longitude = String.format(Locale.ROOT, "%.2f", lon)
        val key = "$latitude,$longitude"
        return try {
            val points = when (val lookup = pointsFor(key, latitude, longitude)) {
                is PointsLookup.Found -> lookup.points
                PointsLookup.OutOfCoverage -> return WeatherResult.OutOfCoverage
                PointsLookup.Unavailable -> return WeatherResult.Unavailable
            }
            fetchForecast(key, points)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            WeatherResult.Unavailable
        }
    }

    private suspend fun pointsFor(key: String, latitude: String, longitude: String): PointsLookup =
        mutex.withLock {
            val now = clock.instant()
            pointsCache[key]?.takeIf { isFresh(it, now) }?.let { return@withLock PointsLookup.Found(it.points) }
            val url = "${WEATHER_ORIGIN}points/$latitude,$longitude"
            when (val outcome = http.get(url)) {
                HttpOutcome.NotFound -> {
                    pointsCache.remove(key)
                    PointsLookup.OutOfCoverage
                }
                HttpOutcome.Failed -> {
                    pointsCache.remove(key)
                    PointsLookup.Unavailable
                }
                is HttpOutcome.Body -> {
                    val points = parsePoints(outcome.text)
                    if (points == null) {
                        pointsCache.remove(key)
                        PointsLookup.Unavailable
                    } else {
                        pointsCache[key] = CachedPoints(points, now)
                        PointsLookup.Found(points)
                    }
                }
            }
        }

    private fun isFresh(cached: CachedPoints, now: Instant): Boolean =
        Duration.between(cached.fetchedAt, now) <= POINTS_MAX_AGE

    private suspend fun fetchForecast(key: String, points: Points): WeatherResult {
        val now = clock.instant()
        val (forecastOutcome, hourlyOutcome) = coroutineScope {
            val forecast = async { http.get(points.forecastUrl) }
            val hourly = async { http.get(points.hourlyUrl) }
            forecast.await() to hourly.await()
        }
        val forecastPeriods = (forecastOutcome as? HttpOutcome.Body)?.let { parsePeriods(it.text) }
        if (forecastPeriods.isNullOrEmpty()) return fail(key)
        val hourlyPeriods = (hourlyOutcome as? HttpOutcome.Body)?.let { parsePeriods(it.text) }
        if (hourlyPeriods.isNullOrEmpty()) return fail(key)

        val period = currentFrom(hourlyPeriods, now) ?: hourlyPeriods.firstOrNull()
        if (period == null) return fail(key)

        val gridpoint = points.gridpointUrl?.let { url ->
            val parsed = when (val outcome = http.get(url)) {
                is HttpOutcome.Body -> parseGridpoint(outcome.text)
                else -> null
            }
            if (parsed == null) dropPoints(key)
            parsed
        }

        val zone = points.zone
        val baseDays = reduceDays(forecastPeriods, zone)
        val days = if (gridpoint == null) {
            baseDays
        } else {
            baseDays.map { day ->
                val from = day.date.atStartOfDay(zone).toInstant()
                val to = day.date.plusDays(1).atStartOfDay(zone).toInstant()
                day.copy(condition = gridpoint.upgrade(day.condition, from, to, coldFrom = now))
            }
        }

        val baseCondition = conditionOf(period.shortForecast, period.isDaytime)
        val condition = gridpoint?.upgrade(baseCondition, now, now.plus(Duration.ofHours(1))) ?: baseCondition
        val current = Current(condition, period.temperatureC, period.windKmh)
        val periods = toPeriods(forecastPeriods, now).map { p ->
            if (gridpoint == null) p else p.copy(condition = gridpoint.upgrade(p.condition, p.start, p.end, coldFrom = now))
        }
        return WeatherResult.Available(
            Forecast(current, days, zone, now, periods),
            gridpoint?.series(periods, now),
        )
    }

    private suspend fun fail(key: String): WeatherResult {
        dropPoints(key)
        return WeatherResult.Unavailable
    }

    private suspend fun dropPoints(key: String) {
        mutex.withLock { pointsCache.remove(key) }
    }

    private fun parsePoints(json: String): Points? = try {
        val properties = Json.parseToJsonElement(json) as? JsonObject
        val body = properties?.get("properties") as? JsonObject ?: return null
        val forecast = body.string("forecast") ?: return null
        val hourly = body.string("forecastHourly") ?: return null
        val gridpoint = body.string("forecastGridData")
        val timeZone = body.string("timeZone") ?: return null
        if (!forecast.startsWith(WEATHER_ORIGIN) ||
            !hourly.startsWith(WEATHER_ORIGIN) ||
            (gridpoint != null && !gridpoint.startsWith(WEATHER_ORIGIN))
        ) {
            return null
        }
        Points(forecast, hourly, gridpoint, ZoneId.of(timeZone))
    } catch (_: Exception) {
        null
    }
}

private fun JsonObject.string(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
