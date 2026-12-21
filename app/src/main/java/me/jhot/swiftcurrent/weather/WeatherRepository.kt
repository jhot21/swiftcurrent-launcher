package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.Duration
import java.time.Instant

private val MIN_MAX_AGE: Duration = Duration.ofMinutes(10)
private val MAX_MAX_AGE: Duration = Duration.ofMinutes(180)
private val STALE_LIMIT: Duration = Duration.ofHours(6)

sealed interface WeatherState {
    data class Showing(val forecast: Forecast, val stale: Boolean) : WeatherState

    data object OutOfCoverage : WeatherState

    data object Unavailable : WeatherState
}

interface Weather {
    suspend fun refreshIfStale(): WeatherState

    /** Fetches now, whatever the cache's age and any earlier failure; a failure still serves the old forecast, marked stale. */
    suspend fun refresh(): WeatherState = refreshIfStale()

    suspend fun series(forecast: Forecast): ForecastSeries?
}

object NoWeather : Weather {
    override suspend fun refreshIfStale(): WeatherState = WeatherState.Unavailable

    override suspend fun series(forecast: Forecast): ForecastSeries? = null
}

class WeatherRepository(
    private val provider: WeatherProvider,
    private val location: LocationSource,
    private val cache: WeatherCache,
    private val clock: Clock,
    private val enabled: suspend () -> Boolean,
    private val maxAge: suspend () -> Duration,
    private val limitMs: Long = 15_000,
    private val retryAfter: Duration = Duration.ofMinutes(5),
) : Weather {
    private val mutex = Mutex()

    @Volatile
    private var failedAt: Instant? = null

    override suspend fun refreshIfStale(): WeatherState = sync(force = false)

    override suspend fun refresh(): WeatherState = sync(force = true)

    private suspend fun sync(force: Boolean): WeatherState =
        try {
            if (!enabled()) {
                WeatherState.Unavailable
            } else {
                val resolvedLocation = arrayOfNulls<Pair<Double, Double>>(1)
                val cachedEntry = arrayOfNulls<CacheEntry>(1)
                withTimeoutOrNull(limitMs) {
                    mutex.withLock { refreshLocked(force, resolvedLocation, cachedEntry) }
                } ?: run {
                    failedAt = clock.instant()
                    timeoutFallback(cachedEntry[0], resolvedLocation[0])
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failedAt = clock.instant()
            WeatherState.Unavailable
        }

    // An unconditional cache read: no lock, freshness or backoff gate, so it never waits behind a sync.
    override suspend fun series(forecast: Forecast): ForecastSeries? =
        try {
            cache.readSeries(forecast.fetchedAt)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private suspend fun refreshLocked(
        force: Boolean,
        resolvedLocation: Array<Pair<Double, Double>?>,
        cachedEntry: Array<CacheEntry?>,
    ): WeatherState {
        val now = clock.instant()
        val entry = cache.read()
            ?.also { cachedEntry[0] = it }
            ?.takeIf { it.providerId == provider.id }
        val ageLimit = maxAge().coerceIn(MIN_MAX_AGE, MAX_MAX_AGE)
        if (!force && entry != null && !isOlderThan(entry.storedAt, now, ageLimit)) {
            return if (entry.outOfCoverage) {
                WeatherState.OutOfCoverage
            } else {
                entry.forecast?.let { WeatherState.Showing(rebase(it, now), stale = false) }
                    ?: WeatherState.Unavailable
            }
        }

        failedAt?.takeUnless { force }?.let { previousFailure ->
            if (now < previousFailure.plus(retryAfter)) return staleFallback(entry, now)
        }

        // The switch may have gone off while this waited for the lock.
        if (!enabled()) return WeatherState.Unavailable
        val fix = location.current()
        if (fix == null) {
            failedAt = clock.instant()
            return staleFallback(entry, now)
        }
        val lat = round2(fix.lat)
        val lon = round2(fix.lon)
        resolvedLocation[0] = lat to lon
        if (!enabled()) return WeatherState.Unavailable

        return when (val result = provider.forecast(lat, lon)) {
            is WeatherResult.Available -> {
                val previous = entry?.takeIf { it.lat == lat && it.lon == lon }?.forecast
                val forecast = carryForward(result.forecast, previous, now)
                cache.write(CacheEntry(provider.id, lat, lon, forecast, outOfCoverage = false, storedAt = now), result.series)
                failedAt = null
                WeatherState.Showing(rebase(forecast, now), stale = false)
            }
            WeatherResult.OutOfCoverage -> {
                cache.write(CacheEntry(provider.id, lat, lon, null, outOfCoverage = true, storedAt = now), null)
                failedAt = null
                WeatherState.OutOfCoverage
            }
            WeatherResult.Unavailable -> {
                failedAt = clock.instant()
                val sameLocation = entry?.takeIf { it.lat == lat && it.lon == lon }
                staleFallback(sameLocation, now)
            }
        }
    }

    private fun timeoutFallback(entry: CacheEntry?, location: Pair<Double, Double>?): WeatherState {
        val now = clock.instant()
        val usable = entry
            ?.takeIf { it.providerId == provider.id }
            ?.takeIf { location == null || (it.lat == location.first && it.lon == location.second) }
        return staleFallback(usable, now)
    }

    private fun staleFallback(entry: CacheEntry?, now: Instant): WeatherState {
        if (entry == null) return WeatherState.Unavailable
        if (isOlderThan(entry.storedAt, now, STALE_LIMIT)) return WeatherState.Unavailable
        if (entry.outOfCoverage) return WeatherState.OutOfCoverage
        val forecast = entry.forecast ?: return WeatherState.Unavailable
        return WeatherState.Showing(rebase(forecast, now), stale = true)
    }

    private fun isOlderThan(storedAt: Instant, now: Instant, limit: Duration): Boolean =
        Duration.between(storedAt, now) > limit

    private fun rebase(forecast: Forecast, now: Instant): Forecast {
        val today = now.atZone(forecast.zone).toLocalDate()
        val days = forecast.days.filter { !it.date.isBefore(today) }
        val periods = forecast.periods.filter { it.end > now }
        return if (days.size == forecast.days.size && periods.size == forecast.periods.size) {
            forecast
        } else {
            forecast.copy(days = days, periods = periods)
        }
    }

    private fun carryForward(forecast: Forecast, previous: Forecast?, now: Instant): Forecast {
        if (previous == null) return forecast
        val today = now.atZone(forecast.zone).toLocalDate()
        val previousHigh = previous.days.firstOrNull { it.date == today }?.highC ?: return forecast
        val newDay = forecast.days.firstOrNull { it.date == today } ?: return forecast
        val high = if (newDay.highC == null) previousHigh else maxOf(newDay.highC, previousHigh)
        if (high == newDay.highC) return forecast
        return forecast.copy(days = forecast.days.map { if (it.date == today) it.copy(highC = high) else it })
    }

    private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
}
