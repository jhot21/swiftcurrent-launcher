package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WeatherCacheTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun sampleEntry() = CacheEntry(
        providerId = "nws",
        lat = 39.75,
        lon = -97.09,
        forecast = Forecast(
            current = Current(Condition.THUNDERSTORM, 21.5, 32.0),
            days = listOf(
                Day(
                    date = LocalDate.of(2026, 12, 15),
                    highC = 8.0,
                    lowC = null,
                    condition = Condition.SLEET,
                    windKmh = null,
                    precipChancePercent = 40,
                ),
                Day(
                    date = LocalDate.of(2026, 12, 16),
                    highC = null,
                    lowC = -3.25,
                    condition = Condition.CLEAR_NIGHT,
                    windKmh = 12.3,
                    precipChancePercent = null,
                ),
            ),
            zone = ZoneId.of("America/Chicago"),
            fetchedAt = Instant.parse("2026-12-15T23:50:00Z"),
            periods = listOf(
                Period(
                    start = Instant.parse("2026-12-15T23:00:00Z"),
                    end = Instant.parse("2026-12-16T00:00:00Z"),
                    isDaytime = true,
                    temperatureC = 5.0,
                    condition = Condition.CLEAR_DAY,
                    text = "Sunny.",
                    precipChancePercent = 0,
                    windKmh = 8.0,
                    windFromDegrees = 180.0,
                ),
                Period(
                    start = Instant.parse("2026-12-16T00:00:00Z"),
                    end = Instant.parse("2026-12-16T12:00:00Z"),
                    isDaytime = false,
                    temperatureC = -3.9,
                    condition = Condition.CLEAR_NIGHT,
                    text = null,
                    precipChancePercent = null,
                    windKmh = null,
                    windFromDegrees = null,
                ),
            ),
        ),
        outOfCoverage = false,
        storedAt = Instant.parse("2026-12-15T23:50:00Z"),
    )

    @Test
    fun round_trips_cache_entry() = runBlocking {
        val file = tmp.newFile("weather.json")
        val cache = FileWeatherCache(file, tmp.root.resolve("weather-series.json"))
        val entry = sampleEntry()

        cache.write(entry, null)

        assertEquals(entry, cache.read())
    }

    @Test
    fun round_trips_out_of_coverage_entry() = runBlocking {
        val file = tmp.newFile("weather.json")
        val cache = FileWeatherCache(file, tmp.root.resolve("weather-series.json"))
        val entry = CacheEntry(
            providerId = "nws",
            lat = 39.75,
            lon = -97.09,
            forecast = null,
            outOfCoverage = true,
            storedAt = Instant.parse("2026-12-15T23:50:00Z"),
        )

        cache.write(entry, null)

        assertEquals(entry, cache.read())
    }

    @Test
    fun decodes_cache_written_before_wind_direction_existed() = runBlocking {
        val file = tmp.newFile("weather.json")
        file.writeText(
            """
            {
              "providerId": "nws",
              "lat": 39.75,
              "lon": -97.09,
              "forecast": {
                "current": {"condition": "CLEAR_DAY", "temperatureC": 10.0, "windKmh": 5.0},
                "days": [{
                  "date": "2026-12-15",
                  "highC": 5.0,
                  "lowC": 1.0,
                  "condition": "CLEAR_DAY",
                  "windKmh": 10.0,
                  "precipChancePercent": 10
                }],
                "zone": "America/Chicago",
                "fetchedAt": "2026-12-15T23:50:00Z"
              },
              "outOfCoverage": false,
              "storedAt": "2026-12-15T23:50:00Z"
            }
            """.trimIndent(),
        )

        val entry = FileWeatherCache(file, tmp.root.resolve("weather-series.json")).read()!!
        assertNull(entry.forecast!!.days.single().windFromDegrees)
    }

    @Test
    fun a_cache_file_without_periods_still_decodes() = runBlocking {
        val file = tmp.newFile("weather.json")
        file.writeText(
            """
            {
              "providerId": "nws",
              "lat": 39.75,
              "lon": -97.09,
              "forecast": {
                "current": {"condition": "CLEAR_DAY", "temperatureC": 10.0, "windKmh": 5.0},
                "days": [],
                "zone": "America/Chicago",
                "fetchedAt": "2026-12-15T23:50:00Z"
              },
              "outOfCoverage": false,
              "storedAt": "2026-12-15T23:50:00Z"
            }
            """.trimIndent(),
        )

        assertEquals(emptyList<Period>(), FileWeatherCache(file, tmp.root.resolve("weather-series.json")).read()!!.forecast!!.periods)
    }

    @Test
    fun missing_file_reads_as_null() = runBlocking {
        val file = tmp.root.resolve("missing.json")
        assertNull(FileWeatherCache(file, tmp.root.resolve("weather-series.json")).read())
    }

    @Test
    fun corrupt_file_reads_as_null() = runBlocking {
        val file = tmp.newFile("weather.json")
        file.writeText("{not json")
        assertNull(FileWeatherCache(file, tmp.root.resolve("weather-series.json")).read())
    }

    @Test
    fun write_leaves_no_temp_file_behind() = runBlocking {
        val file = tmp.root.resolve("weather.json")
        val cache = FileWeatherCache(file, tmp.root.resolve("weather-series.json"))

        cache.write(sampleEntry(), null)
        cache.write(sampleEntry(), null)

        assertEquals(listOf("weather.json"), tmp.root.list()!!.sorted())
    }

    private val fetchedAt = Instant.parse("2026-12-15T23:50:00Z")

    private fun sampleSeries(version: Int = SERIES_VERSION, at: Instant = fetchedAt) = ForecastSeries(
        version = version,
        fetchedAt = at,
        start = Instant.parse("2026-12-15T23:00:00Z"),
        temperatureC = listOf(5.0, null, 4.5),
        feelsLikeC = listOf(3.0, null, 2.5),
        windKmh = listOf(8.0, 9.0, null),
        gustKmh = listOf(null, null, null),
        precipChancePercent = listOf(0, 10, null),
        skyCoverPercent = listOf(20, 30, 40),
        humidityPercent = listOf(50, null, 70),
    )

    private fun cacheIn(root: java.io.File = tmp.root) =
        FileWeatherCache(root.resolve("weather.json"), root.resolve("weather-series.json"))

    @Test
    fun series_round_trips_when_fetchedAt_matches() = runBlocking {
        val cache = cacheIn()
        cache.write(sampleEntry(), sampleSeries())

        assertEquals(sampleSeries(), cache.readSeries(fetchedAt))
    }

    @Test
    fun series_with_a_different_fetchedAt_is_null() = runBlocking {
        val cache = cacheIn()
        cache.write(sampleEntry(), sampleSeries())

        assertNull(cache.readSeries(fetchedAt.plusSeconds(1)))
    }

    @Test
    fun series_with_an_old_version_is_null() = runBlocking {
        val cache = cacheIn()
        cache.write(sampleEntry(), sampleSeries(version = SERIES_VERSION - 1))

        assertNull(cache.readSeries(fetchedAt))
    }

    @Test
    fun a_corrupt_or_missing_series_file_is_null_and_rows_still_read() = runBlocking {
        val cache = cacheIn()
        assertNull(cache.readSeries(fetchedAt))

        cache.write(sampleEntry(), sampleSeries())
        tmp.root.resolve("weather-series.json").writeText("{not json")

        assertNull(cache.readSeries(fetchedAt))
        assertEquals(sampleEntry(), cache.read())
    }

    @Test
    fun a_null_series_write_deletes_the_old_series_file() = runBlocking {
        val cache = cacheIn()
        cache.write(sampleEntry(), sampleSeries())
        assertTrue(tmp.root.resolve("weather-series.json").exists())

        cache.write(sampleEntry(), null)

        assertFalse(tmp.root.resolve("weather-series.json").exists())
        assertNull(cache.readSeries(fetchedAt))
    }

    @Test
    fun a_failed_series_write_still_saves_the_rows_and_leaves_no_series() = runBlocking {
        val oldEntry = sampleEntry()
        val newFetchedAt = fetchedAt.plusSeconds(600)
        val newEntry = oldEntry.copy(forecast = oldEntry.forecast!!.copy(fetchedAt = newFetchedAt))
        cacheIn().write(oldEntry, sampleSeries())

        // A non-empty directory where the series temp file goes makes the series write fail.
        val blocker = tmp.root.resolve("weather-series.json.tmp")
        blocker.mkdir()
        blocker.resolve("keep").writeText("x")

        cacheIn().write(newEntry, sampleSeries(at = newFetchedAt))

        assertEquals(newEntry, cacheIn().read())
        assertFalse(tmp.root.resolve("weather-series.json").exists())
        assertNull(cacheIn().readSeries(newFetchedAt))
    }

    @Test
    fun series_file_is_written_before_the_rows_file() = runBlocking {
        val oldEntry = sampleEntry()
        val newFetchedAt = fetchedAt.plusSeconds(600)
        val newEntry = oldEntry.copy(forecast = oldEntry.forecast!!.copy(fetchedAt = newFetchedAt))
        cacheIn().write(oldEntry, sampleSeries())

        // A directory where the rows temp file goes makes the rows write fail after the series is written.
        tmp.root.resolve("weather.json.tmp").mkdir()
        try {
            cacheIn().write(newEntry, sampleSeries(at = newFetchedAt))
            fail("expected the rows write to fail")
        } catch (_: Exception) {
        }

        val cache = cacheIn()
        assertEquals(oldEntry, cache.read())
        assertNull(cache.readSeries(fetchedAt))
        assertEquals(sampleSeries(at = newFetchedAt), cache.readSeries(newFetchedAt))
    }
}
