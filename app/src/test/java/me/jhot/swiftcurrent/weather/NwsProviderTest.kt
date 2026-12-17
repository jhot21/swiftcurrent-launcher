package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private const val POINTS_URL = "https://api.weather.gov/points/39.75,-97.09"
private const val FORECAST_URL = "https://api.weather.gov/gridpoints/TOP/32,81/forecast"
private const val HOURLY_URL = "https://api.weather.gov/gridpoints/TOP/32,81/forecast/hourly"
private const val GRIDPOINT_URL = "https://api.weather.gov/gridpoints/TOP/32,81"

private class FakeHttp(initial: Map<String, HttpOutcome> = emptyMap()) : WeatherHttp {
    val outcomes = initial.toMutableMap()
    val requests = mutableListOf<String>()

    override suspend fun get(url: String): HttpOutcome {
        requests += url
        return outcomes[url] ?: HttpOutcome.Failed
    }
}

private class MutableClock(var instant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = instant
}

class NwsProviderTest {
    private val pointsJson = javaClass.getResource("/weather/points.json")!!.readText()
    private val forecastJson = javaClass.getResource("/weather/forecast.json")!!.readText()
    private val hourlyJson = javaClass.getResource("/weather/hourly.json")!!.readText()

    private val now = Instant.parse("2026-12-15T23:30:00Z")
    private val clock = MutableClock(now)

    private fun smokeGridpoint() =
        """{"properties":{"weather":{"values":[{"validTime":"2026-12-15T05:00:00+00:00/P2D","value":[{"weather":"smoke","attributes":[]}]}]}}}"""

    private fun points(
        forecast: String = FORECAST_URL,
        hourly: String = HOURLY_URL,
        gridpoint: String = GRIDPOINT_URL,
    ) = """{"properties":{"forecast":"$forecast","forecastHourly":"$hourly","forecastGridData":"$gridpoint","timeZone":"America/Chicago"}}"""

    private fun happyHttp(gridpointBody: String = smokeGridpoint()) = FakeHttp(
        mapOf(
            POINTS_URL to HttpOutcome.Body(pointsJson),
            FORECAST_URL to HttpOutcome.Body(forecastJson),
            HOURLY_URL to HttpOutcome.Body(hourlyJson),
            GRIDPOINT_URL to HttpOutcome.Body(gridpointBody),
        ),
    )

    private fun provider(http: WeatherHttp, clock: Clock = this.clock) = NwsProvider(http, clock)

    @Test
    fun happy_path_requests_points_then_documents_and_builds_forecast() = runBlocking {
        val http = happyHttp()
        val result = provider(http).forecast(39.7456, -97.0892)

        assertEquals(
            listOf(POINTS_URL, FORECAST_URL, HOURLY_URL, GRIDPOINT_URL),
            http.requests,
        )
        val forecast = (result as WeatherResult.Available).forecast
        assertEquals(ZoneId.of("America/Chicago"), forecast.zone)
        assertEquals(3, forecast.days.size)
        assertEquals(Condition.SMOKE, forecast.days[0].condition)
        assertEquals(Condition.SNOW, forecast.days[1].condition)
        assertEquals(Condition.SMOKE, forecast.current.condition)
        assertEquals(2.2222, forecast.current.temperatureC, 0.001)
        assertEquals(8.04672, forecast.current.windKmh!!, 0.001)
        assertEquals(now, forecast.fetchedAt)
    }

    @Test
    fun forecast_carries_periods_with_gridpoint_upgraded_over_each_periods_own_window() = runBlocking {
        // Smoke is valid only for the first period's hour (23:00Z to 00:00Z).
        val narrow = """{"properties":{"weather":{"values":[{"validTime":"2026-12-15T23:00:00+00:00/PT1H","value":[{"weather":"smoke","attributes":[]}]}]}}}"""
        val result = provider(happyHttp(narrow)).forecast(39.7456, -97.0892) as WeatherResult.Available
        val periods = result.forecast.periods
        assertEquals(6, periods.size)
        assertEquals(Condition.SMOKE, periods[0].condition)
        assertEquals(Condition.PARTLY_CLOUDY_NIGHT, periods[1].condition)
        assertEquals("Mostly clear, with a low around 25. South wind around 5 mph.", periods[1].text)
    }

    @Test
    fun a_periods_past_hours_do_not_make_it_cold() = runBlocking {
        // Bitterly cold until now (23:30Z), nothing after: the first period (from 23:00Z) is half over.
        val past = """{"properties":{"windChill":{"uom":"wmoUnit:degC","values":[{"validTime":"2026-12-15T22:00:00+00:00/PT1H30M","value":-20.0}]}}}"""
        val result = provider(happyHttp(past)).forecast(39.7456, -97.0892) as WeatherResult.Available
        assertEquals(Condition.CLEAR_DAY, result.forecast.periods[0].condition)
    }

    @Test
    fun available_result_carries_a_series_stamped_with_the_forecasts_fetchedAt() = runBlocking {
        val result = provider(happyHttp()).forecast(39.7456, -97.0892) as WeatherResult.Available

        val series = result.series!!
        assertEquals(result.forecast.fetchedAt, series.fetchedAt)
        assertEquals(now, series.fetchedAt)
        assertEquals(SERIES_VERSION, series.version)
    }

    @Test
    fun gridpoint_failure_gives_no_series() = runBlocking {
        val http = happyHttp()
        http.outcomes[GRIDPOINT_URL] = HttpOutcome.Failed
        val result = provider(http).forecast(39.7456, -97.0892) as WeatherResult.Available
        assertNull(result.series)
    }

    @Test
    fun forecast_without_gridpoint_has_base_conditions_in_periods() = runBlocking {
        val http = happyHttp()
        http.outcomes[GRIDPOINT_URL] = HttpOutcome.Failed
        val result = provider(http).forecast(39.7456, -97.0892) as WeatherResult.Available
        assertEquals(Condition.CLEAR_DAY, result.forecast.periods[0].condition)
        assertEquals(6, result.forecast.periods.size)
    }

    @Test
    fun points_not_found_is_out_of_coverage() = runBlocking {
        val http = FakeHttp(mapOf(POINTS_URL to HttpOutcome.NotFound))
        assertEquals(WeatherResult.OutOfCoverage, provider(http).forecast(39.7456, -97.0892))
        assertEquals(listOf(POINTS_URL), http.requests)
    }

    @Test
    fun points_failure_is_unavailable() = runBlocking {
        val http = FakeHttp(mapOf(POINTS_URL to HttpOutcome.Failed))
        assertEquals(WeatherResult.Unavailable, provider(http).forecast(39.7456, -97.0892))
        assertEquals(listOf(POINTS_URL), http.requests)
    }

    @Test
    fun forecast_or_hourly_failure_is_unavailable() = runBlocking {
        for (url in listOf(FORECAST_URL, HOURLY_URL)) {
            val http = happyHttp()
            http.outcomes[url] = HttpOutcome.Failed
            assertEquals(url, WeatherResult.Unavailable, provider(http).forecast(39.7456, -97.0892))
        }
    }

    @Test
    fun gridpoint_failure_is_still_available_with_base_conditions() = runBlocking {
        val http = happyHttp()
        http.outcomes[GRIDPOINT_URL] = HttpOutcome.Failed
        val result = provider(http).forecast(39.7456, -97.0892) as WeatherResult.Available
        assertEquals(Condition.CLEAR_DAY, result.forecast.days[0].condition)
        assertEquals(Condition.CLEAR_DAY, result.forecast.current.condition)
    }

    @Test
    fun no_hourly_periods_is_unavailable() = runBlocking {
        val http = happyHttp()
        http.outcomes[HOURLY_URL] = HttpOutcome.Body("""{"properties":{"periods":[]}}""")
        assertEquals(WeatherResult.Unavailable, provider(http).forecast(39.7456, -97.0892))
    }

    @Test
    fun no_forecast_periods_is_unavailable_and_clears_cached_points() = runBlocking {
        val http = happyHttp()
        val subject = provider(http)
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertEquals(1, http.requests.count { it == POINTS_URL })

        val good = http.outcomes[FORECAST_URL]
        http.outcomes[FORECAST_URL] = HttpOutcome.Body("""{"properties":{"periods":[]}}""")
        assertEquals(WeatherResult.Unavailable, subject.forecast(39.7456, -97.0892))
        assertEquals(1, http.requests.count { it == POINTS_URL })

        http.outcomes[FORECAST_URL] = good!!
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertEquals(2, http.requests.count { it == POINTS_URL })
    }

    @Test
    fun missing_forecast_grid_data_is_available_without_gridpoint_request() = runBlocking {
        val http = happyHttp()
        http.outcomes[POINTS_URL] = HttpOutcome.Body(
            """{"properties":{"forecast":"$FORECAST_URL","forecastHourly":"$HOURLY_URL","timeZone":"America/Chicago"}}""",
        )
        val result = provider(http).forecast(39.7456, -97.0892) as WeatherResult.Available
        assertEquals(listOf(POINTS_URL, FORECAST_URL, HOURLY_URL), http.requests)
        assertEquals(Condition.CLEAR_DAY, result.forecast.days[0].condition)
        assertEquals(Condition.CLEAR_DAY, result.forecast.current.condition)
    }

    @Test
    fun foreign_gridpoint_url_is_unavailable_and_never_requested() = runBlocking {
        val http = happyHttp()
        http.outcomes[POINTS_URL] = HttpOutcome.Body(points(gridpoint = "https://evil.example/gridpoint"))
        assertEquals(WeatherResult.Unavailable, provider(http).forecast(39.7456, -97.0892))
        assertEquals(listOf(POINTS_URL), http.requests)
    }

    @Test
    fun same_rounded_location_does_not_refetch_points() = runBlocking {
        val http = happyHttp()
        val subject = provider(http)
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertTrue(subject.forecast(39.7499, -97.0892) is WeatherResult.Available)
        assertEquals(1, http.requests.count { it == POINTS_URL })
    }

    @Test
    fun different_rounded_location_fetches_points_again() = runBlocking {
        val otherPoints = "https://api.weather.gov/points/40.00,-97.00"
        val http = happyHttp()
        http.outcomes[otherPoints] = HttpOutcome.Body(pointsJson)
        val subject = provider(http)
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertTrue(subject.forecast(40.0, -97.0) is WeatherResult.Available)
        assertEquals(1, http.requests.count { it == POINTS_URL })
        assertEquals(1, http.requests.count { it == otherPoints })
    }

    @Test
    fun points_are_refetched_after_seven_days() = runBlocking {
        val http = happyHttp()
        val subject = provider(http)
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        clock.instant = now.plusSeconds(7 * 24 * 3600 + 1)
        // The first-hourly-period fallback is what keeps this Available past the hourly coverage.
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertEquals(2, http.requests.count { it == POINTS_URL })
    }

    @Test
    fun no_hourly_period_covers_now_falls_back_to_first_hourly_period() = runBlocking {
        val http = happyHttp()
        http.outcomes[GRIDPOINT_URL] = HttpOutcome.Failed
        // Last hourly period ends at 2026-12-16T05:00:00Z.
        clock.instant = Instant.parse("2026-12-16T06:00:00Z")
        val forecast = (provider(http).forecast(39.7456, -97.0892) as WeatherResult.Available).forecast
        assertEquals(Condition.CLEAR_DAY, forecast.current.condition)
        assertEquals(2.2222, forecast.current.temperatureC, 0.001)
        assertEquals(8.04672, forecast.current.windKmh!!, 0.001)
    }

    @Test
    fun forecast_failure_clears_cached_points() = runBlocking {
        assertFailureClearsPoints(FORECAST_URL, WeatherResult.Unavailable)
    }

    @Test
    fun hourly_failure_clears_cached_points() = runBlocking {
        assertFailureClearsPoints(HOURLY_URL, WeatherResult.Unavailable)
    }

    @Test
    fun gridpoint_failure_clears_cached_points() = runBlocking {
        assertFailureClearsPoints(GRIDPOINT_URL, WeatherResult.Available::class)
    }

    private suspend fun assertFailureClearsPoints(url: String, expected: Any) {
        val http = happyHttp()
        val subject = provider(http)
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertEquals(1, http.requests.count { it == POINTS_URL })

        val good = http.outcomes[url]
        http.outcomes[url] = HttpOutcome.Failed
        val failed = subject.forecast(39.7456, -97.0892)
        if (expected == WeatherResult.Unavailable) {
            assertEquals(WeatherResult.Unavailable, failed)
        } else {
            assertTrue(failed is WeatherResult.Available)
        }
        assertEquals(1, http.requests.count { it == POINTS_URL })

        http.outcomes[url] = good!!
        assertTrue(subject.forecast(39.7456, -97.0892) is WeatherResult.Available)
        assertEquals(2, http.requests.count { it == POINTS_URL })
    }

    @Test
    fun foreign_document_url_is_unavailable_and_never_requested() = runBlocking {
        val evil = "https://evil.example/forecast"
        val http = happyHttp()
        http.outcomes[POINTS_URL] = HttpOutcome.Body(points(forecast = evil))
        assertEquals(WeatherResult.Unavailable, provider(http).forecast(39.7456, -97.0892))
        assertEquals(listOf(POINTS_URL), http.requests)
    }

    @Test
    fun cancellation_is_rethrown() = runBlocking {
        val http = WeatherHttp { throw CancellationException("stop") }
        try {
            provider(http).forecast(39.7456, -97.0892)
            fail("expected cancellation")
        } catch (e: CancellationException) {
            assertEquals("stop", e.message)
        }
    }
}
