package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")
private val NOW: Instant = Instant.parse("2026-12-15T18:00:00Z")
private val TODAY: LocalDate = LocalDate.of(2026, 12, 15)
private val FIX = Fix(39.7456, -97.0892, NOW)
private const val ROUNDED_LAT = 39.75
private const val ROUNDED_LON = -97.09

private class RepoClock(var instant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = instant
}

private class FakeProvider(override val id: String = "nws") : WeatherProvider {
    var calls = 0
    var lastCall: Pair<Double, Double>? = null
    val results = ArrayDeque<WeatherResult>()
    var onForecast: (suspend (Double, Double) -> WeatherResult)? = null

    fun enqueue(vararg values: WeatherResult) {
        results.addAll(values)
    }

    override suspend fun forecast(lat: Double, lon: Double): WeatherResult {
        calls++
        lastCall = lat to lon
        onForecast?.let { return it(lat, lon) }
        return results.removeFirstOrNull() ?: WeatherResult.Unavailable
    }
}

private class FakeLocation(var fix: Fix? = FIX) : LocationSource {
    var calls = 0
    var failure: Exception? = null
    var onCurrent: (suspend () -> Fix?)? = null

    override suspend fun current(): Fix? {
        calls++
        failure?.let { throw it }
        onCurrent?.let { return it() }
        return fix
    }
}

private class InMemoryCache(var entry: CacheEntry? = null) : WeatherCache {
    var reads = 0
    var writes = 0
    val written = mutableListOf<CacheEntry>()
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    var readBlocker: CompletableDeferred<Unit>? = null
    var series: ForecastSeries? = null
    val writtenSeries = mutableListOf<ForecastSeries?>()
    var seriesReads = 0
    var seriesFailure: Exception? = null

    override suspend fun readSeries(fetchedAt: Instant): ForecastSeries? {
        seriesReads++
        seriesFailure?.let { throw it }
        return series?.takeIf { it.fetchedAt == fetchedAt }
    }

    override suspend fun read(): CacheEntry? {
        reads++
        readFailure?.let { throw it }
        readBlocker?.await()
        return entry
    }

    override suspend fun write(entry: CacheEntry, series: ForecastSeries?) {
        writes++
        writeFailure?.let { throw it }
        this.entry = entry
        this.series = series
        writtenSeries += series
        written += entry
    }
}

private fun day(date: LocalDate = TODAY, high: Double? = 5.0) =
    Day(date, high, 1.0, Condition.CLEAR_DAY, 10.0, 10)

private fun forecast(
    days: List<Day> = listOf(day()),
    zone: ZoneId = CHICAGO,
    fetchedAt: Instant = NOW,
    periods: List<Period> = emptyList(),
) = Forecast(Current(Condition.CLEAR_DAY, 10.0, 5.0), days, zone, fetchedAt, periods)

private fun seriesFor(fetchedAt: Instant = NOW) = ForecastSeries(
    version = SERIES_VERSION,
    fetchedAt = fetchedAt,
    start = Instant.parse("2026-12-15T18:00:00Z"),
    temperatureC = listOf(1.0, 2.0),
    feelsLikeC = listOf(null, null),
    windKmh = listOf(null, null),
    gustKmh = listOf(null, null),
    precipChancePercent = listOf(null, null),
    skyCoverPercent = listOf(null, null),
    humidityPercent = listOf(null, null),
)

private fun period(start: Instant, end: Instant) =
    Period(start, end, true, 5.0, Condition.CLEAR_DAY, null, null, null, null)

private fun cacheEntry(
    providerId: String = "nws",
    lat: Double = ROUNDED_LAT,
    lon: Double = ROUNDED_LON,
    forecast: Forecast? = forecast(),
    outOfCoverage: Boolean = false,
    storedAt: Instant = NOW,
) = CacheEntry(providerId, lat, lon, forecast, outOfCoverage, storedAt)

private fun localInstant(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
    LocalDateTime.of(year, month, day, hour, minute).atZone(CHICAGO).toInstant()

class WeatherRepositoryTest {
    private fun repository(
        provider: FakeProvider = FakeProvider(),
        location: FakeLocation = FakeLocation(),
        cache: InMemoryCache = InMemoryCache(),
        clock: RepoClock = RepoClock(NOW),
        enabled: suspend () -> Boolean = { true },
        maxAge: suspend () -> Duration = { Duration.ofMinutes(30) },
        limitMs: Long = 15_000,
        retryAfter: Duration = Duration.ofMinutes(5),
    ) = WeatherRepository(provider, location, cache, clock, enabled, maxAge, limitMs, retryAfter)

    @Test
    fun a_sync_writes_the_providers_series_with_the_rows() = runBlocking {
        val series = seriesFor()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast(), series)) }
        val cache = InMemoryCache()

        repository(provider, cache = cache).refreshIfStale()

        assertEquals(listOf<ForecastSeries?>(series), cache.writtenSeries)
    }

    @Test
    fun out_of_coverage_writes_a_null_series() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.OutOfCoverage) }
        val cache = InMemoryCache().apply { series = seriesFor() }

        repository(provider, cache = cache).refreshIfStale()

        assertEquals(listOf<ForecastSeries?>(null), cache.writtenSeries)
    }

    @Test
    fun series_is_served_on_the_fresh_cache_timeout_backoff_and_stale_paths() = runBlocking {
        val served = forecast()
        val series = seriesFor()

        // Fresh cache.
        val fresh = InMemoryCache(cacheEntry(forecast = served, storedAt = NOW.minusSeconds(60))).apply { this.series = series }
        val freshRepo = repository(cache = fresh)
        val freshState = freshRepo.refreshIfStale() as WeatherState.Showing
        assertEquals(series, freshRepo.series(freshState.forecast))

        // Timeout fallback.
        val timeoutCache = InMemoryCache(cacheEntry(forecast = served, storedAt = NOW.minus(Duration.ofHours(2)))).apply { this.series = series }
        val timeoutProvider = FakeProvider().apply { onForecast = { _, _ -> awaitCancellation() } }
        val timeoutRepo = repository(timeoutProvider, cache = timeoutCache, limitMs = 100)
        val timeoutState = timeoutRepo.refreshIfStale() as WeatherState.Showing
        assertTrue(timeoutState.stale)
        assertEquals(series, timeoutRepo.series(timeoutState.forecast))

        // Backoff, then the stale fallback it serves.
        val backoffCache = InMemoryCache(cacheEntry(forecast = served, storedAt = NOW.minus(Duration.ofHours(1)))).apply { this.series = series }
        val backoffProvider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val backoffRepo = repository(backoffProvider, cache = backoffCache)
        backoffRepo.refreshIfStale()
        val backoffState = backoffRepo.refreshIfStale() as WeatherState.Showing
        assertEquals(1, backoffProvider.calls)
        assertTrue(backoffState.stale)
        assertEquals(series, backoffRepo.series(backoffState.forecast))
    }

    @Test
    fun series_never_waits_behind_an_in_flight_refresh() = runBlocking {
        val series = seriesFor()
        val started = CompletableDeferred<Unit>()
        val provider = FakeProvider().apply {
            onForecast = { _, _ ->
                started.complete(Unit)
                awaitCancellation()
            }
        }
        val cache = InMemoryCache(cacheEntry(forecast = forecast(), storedAt = NOW.minus(Duration.ofHours(2)))).apply { this.series = series }
        val repo = repository(provider, cache = cache)
        val refresh = launch { repo.refreshIfStale() }
        started.await()

        assertEquals(series, withTimeout(1_000) { repo.series(forecast()) })

        refresh.cancelAndJoin()
    }

    @Test
    fun series_after_carryForward_still_matches() = runBlocking {
        val oldStamp = NOW.minus(Duration.ofHours(1))
        val series = seriesFor(fetchedAt = NOW)
        val previousForecast = forecast(days = listOf(day(high = 9.0)), fetchedAt = oldStamp)
        val previous = cacheEntry(forecast = previousForecast, storedAt = oldStamp)
        val fresh = forecast(days = listOf(day(high = 5.0)), fetchedAt = NOW)
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(fresh, series)) }
        val cache = InMemoryCache(previous)
        val repo = repository(provider, cache = cache)

        val state = repo.refreshIfStale() as WeatherState.Showing

        // The copy path ran: yesterday's higher high won, and the forecast kept the fresh stamp.
        assertEquals(9.0, state.forecast.days.single().highC!!, 0.0)
        assertEquals(fresh.fetchedAt, state.forecast.fetchedAt)
        assertEquals(series, repo.series(state.forecast))
        // The series would not match the old stamp.
        assertNull(repo.series(previousForecast))
    }

    @Test
    fun series_read_failure_is_null() = runBlocking {
        val cache = InMemoryCache().apply { seriesFailure = java.io.IOException("boom") }
        assertNull(repository(cache = cache).series(forecast()))
    }

    @Test
    fun series_read_rethrows_cancellation() = runBlocking {
        val cache = InMemoryCache().apply { seriesFailure = CancellationException("cancelled") }
        try {
            repository(cache = cache).series(forecast())
            fail("expected cancellation")
        } catch (_: CancellationException) {
        }
    }

    @Test
    fun disabled_reads_nothing_and_calls_nothing() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        val location = FakeLocation()
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minusSeconds(60)))

        val state = repository(provider, location, cache, enabled = { false }).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
        assertEquals(0, provider.calls)
        assertEquals(0, location.calls)
        assertEquals(0, cache.reads)
        assertEquals(0, cache.writes)
    }

    @Test
    fun switched_off_while_waiting_for_the_lock_reads_no_location() = runBlocking {
        val location = FakeLocation()
        val provider = FakeProvider()
        var calls = 0
        // On at entry, off by the time the refresh holds the lock.
        val repo = repository(provider, location, enabled = { ++calls == 1 })

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(0, location.calls)
        assertEquals(0, provider.calls)
    }

    @Test
    fun no_fix_without_cache_is_unavailable() = runBlocking {
        val location = FakeLocation(fix = null)
        val state = repository(location = location).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
        assertEquals(1, location.calls)
    }

    @Test
    fun no_fix_with_recent_cache_shows_stale() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(3))))
        val location = FakeLocation(fix = null)
        val provider = FakeProvider()

        val state = repository(provider, location, cache).refreshIfStale()

        assertEquals(WeatherState.Showing(cached, stale = true), state)
        assertEquals(1, location.calls)
        assertEquals(0, provider.calls)
    }

    @Test
    fun no_fix_with_cache_older_than_six_hours_is_unavailable() = runBlocking {
        val cache = InMemoryCache(
            cacheEntry(storedAt = NOW.minus(Duration.ofHours(6)).minusSeconds(1)),
        )
        val location = FakeLocation(fix = null)

        assertEquals(WeatherState.Unavailable, repository(location = location, cache = cache).refreshIfStale())
    }

    @Test
    fun fresh_cache_skips_location_and_provider() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofMinutes(10))))
        val location = FakeLocation(fix = Fix(40.0, -96.0, NOW))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }

        val state = repository(provider, location, cache).refreshIfStale()

        assertEquals(WeatherState.Showing(cached, stale = false), state)
        assertEquals(0, location.calls)
        assertEquals(0, provider.calls)
        assertEquals(0, cache.writes)
    }

    @Test
    fun serving_a_cached_forecast_drops_periods_that_have_ended() = runBlocking {
        val ended = period(NOW.minus(Duration.ofHours(12)), NOW)
        val current = period(NOW.minusSeconds(60), NOW.plus(Duration.ofHours(6)))
        val later = period(NOW.plus(Duration.ofHours(6)), NOW.plus(Duration.ofHours(18)))
        val cached = forecast(periods = listOf(ended, current, later))
        val expected = cached.copy(periods = listOf(current, later))

        val fresh = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofMinutes(10))))
        assertEquals(WeatherState.Showing(expected, stale = false), repository(cache = fresh).refreshIfStale())

        val stale = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(3))))
        val state = repository(location = FakeLocation(fix = null), cache = stale).refreshIfStale()
        assertEquals(WeatherState.Showing(expected, stale = true), state)
    }

    @Test
    fun stale_cache_asks_location_and_writes_new_forecast() = runBlocking {
        val old = forecast()
        val fresh = forecast(days = listOf(day(high = 12.0)))
        val cache = InMemoryCache(cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofMinutes(31))))
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(fresh)) }

        val state = repository(provider, location, cache).refreshIfStale()

        assertEquals(WeatherState.Showing(fresh, stale = false), state)
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
        assertEquals(ROUNDED_LAT to ROUNDED_LON, provider.lastCall)
        assertEquals(1, cache.writes)
        assertEquals(cacheEntry(forecast = fresh, storedAt = NOW), cache.written.single())
    }

    @Test
    fun max_age_is_read_each_call() = runBlocking {
        var minutes = 30L
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofMinutes(15))))
        val location = FakeLocation()
        val provider = FakeProvider().apply {
            enqueue(
                WeatherResult.Available(forecast()),
                WeatherResult.Available(forecast()),
            )
        }
        val repo = repository(provider, location, cache, maxAge = { Duration.ofMinutes(minutes) })

        assertEquals(WeatherState.Showing(forecast(), stale = false), repo.refreshIfStale())
        assertEquals(0, location.calls)

        minutes = 10L
        repo.refreshIfStale()
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun max_age_is_clamped_between_ten_and_one_hundred_eighty_minutes() = runBlocking {
        fun callsFor(ageMinutes: Long, maxAgeMinutes: Long): Pair<Int, Int> = runBlocking {
            val location = FakeLocation()
            val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
            val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofMinutes(ageMinutes))))
            repository(
                provider,
                location,
                cache,
                maxAge = { Duration.ofMinutes(maxAgeMinutes) },
            ).refreshIfStale()
            location.calls to provider.calls
        }

        assertEquals(0 to 0, callsFor(ageMinutes = 9, maxAgeMinutes = 5))
        assertEquals(1 to 1, callsFor(ageMinutes = 11, maxAgeMinutes = 5))
        assertEquals(0 to 0, callsFor(ageMinutes = 170, maxAgeMinutes = 600))
        assertEquals(1 to 1, callsFor(ageMinutes = 190, maxAgeMinutes = 600))
    }

    @Test
    fun provider_failure_falls_back_to_same_location_cache_up_to_six_hours() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(2))))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        val state = repository(provider, cache = cache).refreshIfStale()

        assertEquals(WeatherState.Showing(cached, stale = true), state)
        assertEquals(1, provider.calls)
    }

    @Test
    fun provider_failure_accepts_cache_at_exactly_six_hours() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(6))))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        assertEquals(WeatherState.Showing(cached, stale = true), repository(provider, cache = cache).refreshIfStale())
    }

    @Test
    fun provider_failure_with_cache_older_than_six_hours_is_unavailable() = runBlocking {
        val cache = InMemoryCache(
            cacheEntry(storedAt = NOW.minus(Duration.ofHours(6)).minusSeconds(1)),
        )
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        assertEquals(WeatherState.Unavailable, repository(provider, cache = cache).refreshIfStale())
    }

    @Test
    fun provider_unavailable_backs_off_with_stale_cache() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(2))))
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        assertEquals(WeatherState.Showing(cached, stale = true), repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Showing(cached, stale = true), repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun provider_unavailable_backs_off_without_cache() = runBlocking {
        val cache = InMemoryCache()
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun a_forced_refresh_fetches_even_when_the_cache_is_fresh() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast(), seriesFor())) }
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minusSeconds(60)))

        val state = repository(provider, cache = cache).refresh()

        assertEquals(1, provider.calls)
        assertTrue(state is WeatherState.Showing && !state.stale)
        assertEquals(1, cache.writes)
    }

    @Test
    fun a_forced_refresh_ignores_the_failure_backoff() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable, WeatherResult.Available(forecast(), seriesFor())) }
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofHours(2))))
        val repo = repository(provider, cache = cache)

        repo.refreshIfStale()
        val state = repo.refresh()

        assertEquals(2, provider.calls)
        assertTrue(state is WeatherState.Showing && !state.stale)
    }

    @Test
    fun a_forced_refresh_that_fails_serves_the_old_forecast_as_stale() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minusSeconds(60)))

        val state = repository(provider, cache = cache).refresh()

        assertEquals(1, provider.calls)
        assertTrue(state is WeatherState.Showing && state.stale)
    }

    @Test
    fun provider_unavailable_retries_after_backoff() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val location = FakeLocation()
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofHours(2))))
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        repo.refreshIfStale()
        clock.instant = NOW.plus(Duration.ofMinutes(5)).plusSeconds(1)
        repo.refreshIfStale()

        assertEquals(2, location.calls)
        assertEquals(2, provider.calls)
    }

    @Test
    fun success_after_backoff_clears_failed_attempt() = runBlocking {
        val old = forecast()
        val fresh = forecast(days = listOf(day(high = 12.0)))
        val later = forecast(days = listOf(day(high = 14.0)))
        val cache = InMemoryCache(cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofHours(2))))
        val location = FakeLocation()
        val provider = FakeProvider().apply {
            enqueue(WeatherResult.Unavailable, WeatherResult.Available(fresh), WeatherResult.Available(later))
        }
        val clock = RepoClock(NOW)
        val repo = repository(
            provider,
            location,
            cache,
            clock = clock,
            retryAfter = Duration.ofMinutes(10),
        )

        repo.refreshIfStale()
        clock.instant = NOW.plus(Duration.ofMinutes(11))
        assertEquals(WeatherState.Showing(fresh, stale = false), repo.refreshIfStale())
        assertEquals(2, provider.calls)

        // Move back inside the original failure window with a stale cache: only a cleared
        // failedAt lets this refresh call the provider instead of backing off.
        clock.instant = NOW.plus(Duration.ofMinutes(5))
        cache.entry = cacheEntry(forecast = fresh, storedAt = NOW.minus(Duration.ofHours(2)))
        assertEquals(WeatherState.Showing(later, stale = false), repo.refreshIfStale())
        assertEquals(3, location.calls)
        assertEquals(3, provider.calls)
    }

    @Test
    fun no_fix_backs_off() = runBlocking {
        val location = FakeLocation(fix = null)
        val provider = FakeProvider()
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, clock = clock)

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(1, location.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(1, location.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(5)).plusSeconds(1)
        location.fix = FIX
        provider.enqueue(WeatherResult.Available(forecast()))
        assertEquals(WeatherState.Showing(forecast(), stale = false), repo.refreshIfStale())
        assertEquals(2, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun timeout_backs_off() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(2))))
        val location = FakeLocation()
        val provider = FakeProvider().apply { onForecast = { _, _ -> awaitCancellation() } }
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock, limitMs = 100)

        assertEquals(WeatherState.Showing(cached, stale = true), repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Showing(cached, stale = true), repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(5)).plusSeconds(1)
        provider.onForecast = null
        provider.enqueue(WeatherResult.Available(forecast(days = listOf(day(high = 12.0)))))
        repo.refreshIfStale()
        assertEquals(2, location.calls)
        assertEquals(2, provider.calls)
    }

    @Test
    fun fresh_cache_is_still_returned_during_backoff() = runBlocking {
        val cached = forecast()
        val fresh = forecast(days = listOf(day(high = 12.0)))
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(2))))
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        repo.refreshIfStale()
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        cache.entry = cacheEntry(forecast = fresh, storedAt = NOW)

        assertEquals(WeatherState.Showing(fresh, stale = false), repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun out_of_coverage_does_not_start_backoff() = runBlocking {
        val cache = InMemoryCache()
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.OutOfCoverage) }
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        assertEquals(WeatherState.OutOfCoverage, repo.refreshIfStale())
        cache.entry = null
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        provider.enqueue(WeatherResult.Available(forecast()))

        assertEquals(WeatherState.Showing(forecast(), stale = false), repo.refreshIfStale())
        assertEquals(2, location.calls)
        assertEquals(2, provider.calls)
    }

    @Test
    fun out_of_coverage_clears_previous_failure() = runBlocking {
        val old = forecast()
        val later = forecast(days = listOf(day(high = 14.0)))
        val cache = InMemoryCache(cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofHours(2))))
        val location = FakeLocation()
        val provider = FakeProvider().apply {
            enqueue(
                WeatherResult.Unavailable,
                WeatherResult.OutOfCoverage,
                WeatherResult.Available(later),
            )
        }
        val clock = RepoClock(NOW)
        val repo = repository(
            provider,
            location,
            cache,
            clock = clock,
            retryAfter = Duration.ofMinutes(10),
        )

        repo.refreshIfStale()
        clock.instant = NOW.plus(Duration.ofMinutes(11))
        assertEquals(WeatherState.OutOfCoverage, repo.refreshIfStale())
        assertEquals(2, provider.calls)

        // Back inside the original failure window with a stale cache: OutOfCoverage must
        // have cleared failedAt, so this refresh calls the provider.
        clock.instant = NOW.plus(Duration.ofMinutes(5))
        cache.entry = cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofHours(2)))
        assertEquals(WeatherState.Showing(later, stale = false), repo.refreshIfStale())
        assertEquals(3, location.calls)
        assertEquals(3, provider.calls)
    }

    @Test
    fun disabled_does_not_start_backoff() = runBlocking {
        var enabled = false
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        val location = FakeLocation()
        val cache = InMemoryCache()
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock, enabled = { enabled })

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(0, location.calls)

        enabled = true
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Showing(forecast(), stale = false), repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun retry_after_is_configurable() = runBlocking {
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }
        val location = FakeLocation()
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofHours(2))))
        val clock = RepoClock(NOW)
        val repo = repository(
            provider,
            location,
            cache,
            clock = clock,
            retryAfter = Duration.ofMinutes(1),
        )

        repo.refreshIfStale()
        clock.instant = NOW.plus(Duration.ofSeconds(30))
        repo.refreshIfStale()
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(1)).plusSeconds(1)
        repo.refreshIfStale()
        assertEquals(2, location.calls)
        assertEquals(2, provider.calls)
    }

    @Test
    fun provider_exception_backs_off() = runBlocking {
        val provider = FakeProvider().apply {
            onForecast = { _, _ -> throw IllegalStateException("boom") }
        }
        val location = FakeLocation()
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, clock = clock)

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun location_exception_backs_off() = runBlocking {
        val location = FakeLocation().apply { failure = IllegalStateException("boom") }
        val clock = RepoClock(NOW)
        val repo = repository(location = location, clock = clock)

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(1, location.calls)
    }

    @Test
    fun cache_read_exception_backs_off() = runBlocking {
        val cache = InMemoryCache().apply { readFailure = IllegalStateException("boom") }
        val location = FakeLocation()
        val clock = RepoClock(NOW)
        val repo = repository(location = location, cache = cache, clock = clock)

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        cache.readFailure = null
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(2, cache.reads)
        assertEquals(0, location.calls)
    }

    @Test
    fun cache_write_exception_backs_off() = runBlocking {
        val cache = InMemoryCache().apply { writeFailure = IllegalStateException("boom") }
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        val location = FakeLocation()
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Unavailable, repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun moved_location_never_sees_other_city_cache_on_failure() = runBlocking {
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofMinutes(45))))
        val location = FakeLocation(fix = Fix(40.0, -96.0, NOW))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        val state = repository(provider, location, cache).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
        assertEquals(1, provider.calls)
        assertEquals(40.0 to -96.0, provider.lastCall)
    }

    @Test
    fun cache_from_different_provider_is_ignored() = runBlocking {
        val fresh = forecast(days = listOf(day(high = 9.0)))
        val cache = InMemoryCache(cacheEntry(providerId = "other", storedAt = NOW))
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(fresh)) }

        val state = repository(provider, location, cache).refreshIfStale()

        assertEquals(WeatherState.Showing(fresh, stale = false), state)
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun out_of_coverage_is_remembered_until_max_age() = runBlocking {
        val clock = RepoClock(NOW)
        val cache = InMemoryCache()
        val location = FakeLocation()
        val provider = FakeProvider().apply {
            enqueue(
                WeatherResult.OutOfCoverage,
                WeatherResult.Available(forecast(days = listOf(day(high = 11.0)))),
            )
        }
        val repo = repository(provider, location, cache, clock = clock)

        assertEquals(WeatherState.OutOfCoverage, repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)
        assertEquals(
            cacheEntry(forecast = null, outOfCoverage = true, storedAt = NOW),
            cache.written.first(),
        )

        clock.instant = NOW.plus(Duration.ofMinutes(10))
        assertEquals(WeatherState.OutOfCoverage, repo.refreshIfStale())
        assertEquals(1, location.calls)
        assertEquals(1, provider.calls)

        clock.instant = NOW.plus(Duration.ofMinutes(31))
        val state = repo.refreshIfStale()
        assertEquals(WeatherState.Showing(forecast(days = listOf(day(high = 11.0))), stale = false), state)
        assertEquals(2, location.calls)
        assertEquals(2, provider.calls)
    }

    @Test
    fun stale_fallback_on_recent_out_of_coverage_cache_is_out_of_coverage() = runBlocking {
        val cache = InMemoryCache(
            cacheEntry(
                forecast = null,
                outOfCoverage = true,
                storedAt = NOW.minus(Duration.ofHours(2)),
            ),
        )
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        assertEquals(WeatherState.OutOfCoverage, repository(provider, cache = cache).refreshIfStale())
        assertEquals(1, provider.calls)
    }

    @Test
    fun stale_fallback_on_expired_out_of_coverage_cache_is_unavailable() = runBlocking {
        val cache = InMemoryCache(
            cacheEntry(
                forecast = null,
                outOfCoverage = true,
                storedAt = NOW.minus(Duration.ofHours(6)).minusSeconds(1),
            ),
        )
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        assertEquals(WeatherState.Unavailable, repository(provider, cache = cache).refreshIfStale())
        assertEquals(1, provider.calls)
    }

    @Test
    fun rebase_drops_past_days_on_fresh_cache_hit() = runBlocking {
        val writtenAt = localInstant(2026, 12, 15, 23, 50)
        val readAt = localInstant(2026, 12, 16, 0, 10)
        val oldDate = LocalDate.of(2026, 12, 15)
        val newDate = LocalDate.of(2026, 12, 16)
        val cached = forecast(
            days = listOf(day(oldDate, 8.0), day(newDate, 6.0)),
            fetchedAt = writtenAt,
        )
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = writtenAt))
        val location = FakeLocation()

        val state = repository(location = location, cache = cache, clock = RepoClock(readAt)).refreshIfStale()

        val showing = state as WeatherState.Showing
        assertFalse(showing.stale)
        assertEquals(listOf(newDate), showing.forecast.days.map { it.date })
        assertEquals(0, location.calls)
    }

    @Test
    fun rebase_drops_past_days_on_no_fix_fallback() = runBlocking {
        val writtenAt = localInstant(2026, 12, 15, 23, 50)
        val readAt = localInstant(2026, 12, 16, 0, 10)
        val oldDate = LocalDate.of(2026, 12, 15)
        val newDate = LocalDate.of(2026, 12, 16)
        val cached = forecast(days = listOf(day(oldDate, 8.0), day(newDate, 6.0)), fetchedAt = writtenAt)
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = writtenAt))
        val location = FakeLocation(fix = null)

        val state = repository(
            location = location,
            cache = cache,
            clock = RepoClock(readAt),
            maxAge = { Duration.ofMinutes(10) },
        ).refreshIfStale()

        val showing = state as WeatherState.Showing
        assertTrue(showing.stale)
        assertEquals(listOf(newDate), showing.forecast.days.map { it.date })
        assertEquals(1, location.calls)
    }

    @Test
    fun rebase_drops_past_days_on_provider_failure_fallback() = runBlocking {
        val writtenAt = localInstant(2026, 12, 15, 23, 50)
        val readAt = localInstant(2026, 12, 16, 0, 10)
        val oldDate = LocalDate.of(2026, 12, 15)
        val newDate = LocalDate.of(2026, 12, 16)
        val cached = forecast(days = listOf(day(oldDate, 8.0), day(newDate, 6.0)), fetchedAt = writtenAt)
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = writtenAt))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Unavailable) }

        val state = repository(
            provider = provider,
            cache = cache,
            clock = RepoClock(readAt),
            maxAge = { Duration.ofMinutes(10) },
        ).refreshIfStale()

        val showing = state as WeatherState.Showing
        assertTrue(showing.stale)
        assertEquals(listOf(newDate), showing.forecast.days.map { it.date })
    }

    @Test
    fun timeout_falls_back_to_stale_cache_without_throwing() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(2))))
        val provider = FakeProvider().apply { onForecast = { _, _ -> awaitCancellation() } }

        val state = repository(provider, cache = cache, limitMs = 100).refreshIfStale()

        assertEquals(WeatherState.Showing(cached, stale = true), state)
    }

    @Test
    fun timeout_fallback_does_not_read_cache_again() = runBlocking {
        val cached = forecast()
        val cache = InMemoryCache(cacheEntry(forecast = cached, storedAt = NOW.minus(Duration.ofHours(2))))
        val provider = FakeProvider().apply { onForecast = { _, _ -> awaitCancellation() } }

        val state = repository(provider, cache = cache, limitMs = 100).refreshIfStale()

        assertEquals(WeatherState.Showing(cached, stale = true), state)
        assertEquals(1, cache.reads)
    }

    @Test
    fun timeout_while_cache_read_is_stuck_is_unavailable() = runBlocking {
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofHours(2))))
        cache.readBlocker = CompletableDeferred()

        val state = repository(cache = cache, limitMs = 100).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
        assertEquals(1, cache.reads)
    }

    @Test
    fun timeout_at_a_different_location_does_not_show_other_city_cache() = runBlocking {
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofHours(2))))
        val location = FakeLocation(fix = Fix(40.0, -96.0, NOW))
        val provider = FakeProvider().apply { onForecast = { _, _ -> awaitCancellation() } }

        val state = repository(provider, location, cache, limitMs = 100).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
    }

    @Test
    fun timeout_without_cache_is_unavailable() = runBlocking {
        val provider = FakeProvider().apply { onForecast = { _, _ -> awaitCancellation() } }

        val state = repository(provider, limitMs = 100).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
    }

    @Test
    fun caller_cancellation_propagates() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val provider = FakeProvider().apply {
            onForecast = { _, _ ->
                started.complete(Unit)
                awaitCancellation()
            }
        }
        val repo = repository(provider)
        var cancelled = false
        var returned = false

        val job = launch {
            try {
                repo.refreshIfStale()
                returned = true
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        started.await()
        job.cancelAndJoin()

        assertTrue(cancelled)
        assertFalse(returned)
        assertTrue(job.isCancelled)
    }

    @Test
    fun caller_cancellation_while_provider_runs_does_not_start_backoff() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val provider = FakeProvider().apply {
            onForecast = { _, _ ->
                started.complete(Unit)
                awaitCancellation()
            }
        }
        val location = FakeLocation()
        val cache = InMemoryCache()
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        val job = launch { repo.refreshIfStale() }
        started.await()
        job.cancelAndJoin()

        provider.onForecast = null
        provider.enqueue(WeatherResult.Available(forecast()))
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Showing(forecast(), stale = false), repo.refreshIfStale())
        assertEquals(2, location.calls)
        assertEquals(2, provider.calls)
    }

    @Test
    fun caller_cancellation_while_location_runs_does_not_start_backoff() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val location = FakeLocation().apply {
            onCurrent = {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        val cache = InMemoryCache()
        val clock = RepoClock(NOW)
        val repo = repository(provider, location, cache, clock = clock)

        val job = launch { repo.refreshIfStale() }
        started.await()
        job.cancelAndJoin()

        location.onCurrent = null
        clock.instant = NOW.plus(Duration.ofMinutes(1))
        assertEquals(WeatherState.Showing(forecast(), stale = false), repo.refreshIfStale())
        assertEquals(2, location.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun opting_out_between_location_and_provider_skips_provider() = runBlocking {
        var checks = 0
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        val location = FakeLocation()
        val cache = InMemoryCache()

        val state = repository(
            provider,
            location,
            cache,
            enabled = {
                checks++
                checks <= 2 // entry and under the lock; off once the location has been read
            },
        ).refreshIfStale()

        assertEquals(WeatherState.Unavailable, state)
        assertEquals(3, checks)
        assertEquals(1, location.calls)
        assertEquals(0, provider.calls)
        assertEquals(0, cache.writes)
    }

    @Test
    fun carry_forward_fills_missing_today_high() = runBlocking {
        val old = forecast(days = listOf(day(TODAY, 8.0)))
        val new = forecast(days = listOf(day(TODAY, null)))
        val cache = InMemoryCache(cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofHours(1))))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(new)) }

        val state = repository(provider, cache = cache).refreshIfStale() as WeatherState.Showing

        assertEquals(8.0, state.forecast.days.single().highC)
    }

    @Test
    fun carry_forward_keeps_larger_high() = runBlocking {
        for ((oldHigh, newHigh, expected) in listOf(
            Triple(8.0, 10.0, 10.0),
            Triple(8.0, 6.0, 8.0),
        )) {
            val old = forecast(days = listOf(day(TODAY, oldHigh)))
            val new = forecast(days = listOf(day(TODAY, newHigh)))
            val cache = InMemoryCache(cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofHours(1))))
            val provider = FakeProvider().apply { enqueue(WeatherResult.Available(new)) }

            val state = repository(provider, cache = cache).refreshIfStale() as WeatherState.Showing

            assertEquals("old $oldHigh new $newHigh", expected, state.forecast.days.single().highC)
        }
    }

    @Test
    fun carry_forward_does_not_cross_dates() = runBlocking {
        val yesterday = TODAY.minusDays(1)
        val old = forecast(days = listOf(day(yesterday, 8.0)))
        val new = forecast(days = listOf(day(TODAY, null)))
        val cache = InMemoryCache(cacheEntry(forecast = old, storedAt = NOW.minus(Duration.ofHours(1))))
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(new)) }

        val state = repository(provider, cache = cache).refreshIfStale() as WeatherState.Showing

        assertEquals(null, state.forecast.days.single().highC)
    }

    @Test
    fun carry_forward_does_not_cross_providers() = runBlocking {
        val old = forecast(days = listOf(day(TODAY, 8.0)))
        val new = forecast(days = listOf(day(TODAY, null)))
        val cache = InMemoryCache(
            cacheEntry(providerId = "other", forecast = old, storedAt = NOW.minus(Duration.ofHours(1))),
        )
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(new)) }

        val state = repository(provider, cache = cache).refreshIfStale() as WeatherState.Showing

        assertEquals(null, state.forecast.days.single().highC)
    }

    @Test
    fun carry_forward_does_not_cross_locations() = runBlocking {
        val old = forecast(days = listOf(day(TODAY, 8.0)))
        val new = forecast(days = listOf(day(TODAY, null)))
        val cache = InMemoryCache(
            cacheEntry(lat = 40.0, lon = -96.0, forecast = old, storedAt = NOW.minus(Duration.ofHours(1))),
        )
        val location = FakeLocation()
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(new)) }

        val state = repository(provider, location, cache).refreshIfStale() as WeatherState.Showing

        assertEquals(null, state.forecast.days.single().highC)
    }

    @Test
    fun provider_exception_becomes_unavailable() = runBlocking {
        val provider = FakeProvider().apply {
            onForecast = { _, _ -> throw IllegalStateException("boom") }
        }
        assertEquals(WeatherState.Unavailable, repository(provider).refreshIfStale())
    }

    @Test
    fun location_exception_becomes_unavailable() = runBlocking {
        val location = FakeLocation().apply { failure = IllegalStateException("boom") }
        val cache = InMemoryCache(cacheEntry(storedAt = NOW.minus(Duration.ofHours(1))))
        assertEquals(WeatherState.Unavailable, repository(location = location, cache = cache).refreshIfStale())
    }

    @Test
    fun cache_read_exception_becomes_unavailable() = runBlocking {
        val cache = InMemoryCache().apply { readFailure = IllegalStateException("boom") }
        assertEquals(WeatherState.Unavailable, repository(cache = cache).refreshIfStale())
    }

    @Test
    fun cache_write_exception_becomes_unavailable() = runBlocking {
        val cache = InMemoryCache().apply { writeFailure = IllegalStateException("boom") }
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        assertEquals(WeatherState.Unavailable, repository(provider, cache = cache).refreshIfStale())
    }

    @Test
    fun cancellation_from_provider_propagates() = runBlocking {
        val provider = FakeProvider().apply {
            onForecast = { _, _ -> throw CancellationException("cancelled") }
        }
        try {
            repository(provider).refreshIfStale()
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }

    @Test
    fun cancellation_from_location_propagates() = runBlocking {
        val location = FakeLocation().apply { failure = CancellationException("cancelled") }
        try {
            repository(location = location).refreshIfStale()
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }

    @Test
    fun cancellation_from_cache_write_propagates() = runBlocking {
        val cache = InMemoryCache().apply { writeFailure = CancellationException("cancelled") }
        val provider = FakeProvider().apply { enqueue(WeatherResult.Available(forecast())) }
        try {
            repository(provider, cache = cache).refreshIfStale()
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }

    @Test
    fun cancellation_from_cache_propagates() = runBlocking {
        val cache = InMemoryCache().apply { readFailure = CancellationException("cancelled") }
        try {
            repository(cache = cache).refreshIfStale()
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }

    @Test
    fun concurrent_calls_make_one_provider_call() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val fresh = forecast(days = listOf(day(TODAY, 12.0)))
        val provider = FakeProvider().apply {
            onForecast = { _, _ ->
                entered.complete(Unit)
                release.await()
                WeatherResult.Available(fresh)
            }
        }
        val location = FakeLocation()
        val cache = InMemoryCache()
        val repo = repository(provider, location, cache)

        val first = async { repo.refreshIfStale() }
        entered.await()
        val second = async { repo.refreshIfStale() }
        yield()
        release.complete(Unit)
        val results = awaitAll(first, second)

        assertEquals(1, provider.calls)
        assertEquals(1, location.calls)
        assertEquals(1, cache.writes)
        assertEquals(
            listOf(
                WeatherState.Showing(fresh, stale = false),
                WeatherState.Showing(fresh, stale = false),
            ),
            results,
        )
    }

    @Test
    fun no_weather_is_unavailable() = runBlocking {
        val weather: Weather = NoWeather
        assertEquals(WeatherState.Unavailable, weather.refreshIfStale())
    }
}
