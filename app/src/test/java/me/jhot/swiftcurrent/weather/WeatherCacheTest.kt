package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        val cache = FileWeatherCache(file)
        val entry = sampleEntry()

        cache.write(entry)

        assertEquals(entry, cache.read())
    }

    @Test
    fun round_trips_out_of_coverage_entry() = runBlocking {
        val file = tmp.newFile("weather.json")
        val cache = FileWeatherCache(file)
        val entry = CacheEntry(
            providerId = "nws",
            lat = 39.75,
            lon = -97.09,
            forecast = null,
            outOfCoverage = true,
            storedAt = Instant.parse("2026-12-15T23:50:00Z"),
        )

        cache.write(entry)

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

        val entry = FileWeatherCache(file).read()!!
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

        assertEquals(emptyList<Period>(), FileWeatherCache(file).read()!!.forecast!!.periods)
    }

    @Test
    fun missing_file_reads_as_null() = runBlocking {
        val file = tmp.root.resolve("missing.json")
        assertNull(FileWeatherCache(file).read())
    }

    @Test
    fun corrupt_file_reads_as_null() = runBlocking {
        val file = tmp.newFile("weather.json")
        file.writeText("{not json")
        assertNull(FileWeatherCache(file).read())
    }

    @Test
    fun write_leaves_no_temp_file_behind() = runBlocking {
        val file = tmp.root.resolve("weather.json")
        val cache = FileWeatherCache(file)

        cache.write(sampleEntry())
        cache.write(sampleEntry())

        assertEquals(listOf("weather.json"), tmp.root.list()!!.sorted())
    }
}
