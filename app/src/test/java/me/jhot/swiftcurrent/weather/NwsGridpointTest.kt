package me.jhot.swiftcurrent.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class NwsGridpointTest {
    private val gridpointJson = javaClass.getResource("/weather/gridpoint.json")!!.readText()

    private val from = Instant.parse("2026-12-16T17:00:00Z")
    private val to = Instant.parse("2026-12-16T18:00:00Z")

    private fun grid(
        weather: String? = null,
        windSpeed: String? = null,
        windGust: String? = null,
        heatIndex: String? = null,
        windChill: String? = null,
    ): String {
        val series = listOfNotNull(
            weather?.let { "\"weather\":$it" },
            windSpeed?.let { "\"windSpeed\":$it" },
            windGust?.let { "\"windGust\":$it" },
            heatIndex?.let { "\"heatIndex\":$it" },
            windChill?.let { "\"windChill\":$it" },
        ).joinToString(",")
        return """{"properties":{$series}}"""
    }

    private fun weatherSeries(vararg values: Pair<String, String>) =
        """{"values":[${values.joinToString(",") { (validTime, value) -> """{"validTime":"$validTime","value":$value}""" }}]}"""

    private fun numberSeries(uom: String, vararg values: Pair<String, String>) =
        """{"uom":"$uom","values":[${values.joinToString(",") { (validTime, value) -> """{"validTime":"$validTime","value":$value}""" }}]}"""

    private fun weatherWindow(weather: String, base: Condition = Condition.CLEAR_DAY): Condition =
        parseGridpoint(grid(weather = weatherSeries("2026-12-16T17:00:00+00:00/PT2H" to weather)))!!
            .upgrade(base, from, to)

    @Test
    fun parses_fixture() {
        assertEquals(true, parseGridpoint(gridpointJson) != null)
    }

    @Test
    fun empty_or_garbage_is_null() {
        assertNull(parseGridpoint("{}"))
        assertNull(parseGridpoint("not json"))
    }

    @Test
    fun reads_duration_valid_time() {
        val entry = """[{"weather":"smoke","attributes":[]}]"""
        val gridpoint = parseGridpoint(
            grid(weather = weatherSeries("2026-12-16T17:00:00+00:00/PT2H" to entry)),
        )!!
        assertEquals(Condition.SMOKE, gridpoint.upgrade(Condition.CLEAR_DAY, from, to))
    }

    @Test
    fun reads_day_duration_valid_time() {
        val entry = """[{"weather":"smoke","attributes":[]}]"""
        val gridpoint = parseGridpoint(
            grid(weather = weatherSeries("2026-12-16T17:00:00+00:00/P1DT1H" to entry)),
        )!!
        val laterFrom = Instant.parse("2026-12-17T17:30:00Z")
        val laterTo = Instant.parse("2026-12-17T18:00:00Z")
        assertEquals(Condition.SMOKE, gridpoint.upgrade(Condition.CLEAR_DAY, laterFrom, laterTo))
    }

    @Test
    fun reads_absolute_valid_time() {
        val entry = """[{"weather":"smoke","attributes":[]}]"""
        val gridpoint = parseGridpoint(
            grid(weather = weatherSeries("2026-12-16T17:00:00+00:00/2026-12-16T19:00:00+00:00" to entry)),
        )!!
        assertEquals(Condition.SMOKE, gridpoint.upgrade(Condition.CLEAR_DAY, from, to))
    }

    @Test
    fun window_overlapping_only_second_entry_returns_that_entry() {
        val thunderstorms = """[{"weather":"thunderstorms","attributes":[]}]"""
        val snow = """[{"weather":"snow","attributes":[]}]"""
        val gridpoint = parseGridpoint(
            grid(
                weather = weatherSeries(
                    "2026-12-16T16:00:00+00:00/PT1H" to thunderstorms,
                    "2026-12-16T17:00:00+00:00/PT1H" to snow,
                ),
            ),
        )!!
        assertEquals(Condition.SNOW, gridpoint.upgrade(Condition.CLEAR_DAY, from, to))
    }

    @Test
    fun upgrades_weather_codes_by_precedence() {
        assertEquals(Condition.SMOKE, weatherWindow("""[{"weather":"smoke","attributes":[]}]"""))
        assertEquals(
            Condition.THUNDERSTORM,
            weatherWindow("""[{"weather":"smoke","attributes":[]}]""", Condition.THUNDERSTORM),
        )
        assertEquals(
            Condition.HAZE,
            weatherWindow("""[{"weather":"haze","attributes":[]}]""", Condition.FOG),
        )
        assertEquals(Condition.DUST, weatherWindow("""[{"weather":"blowing_dust","attributes":[]}]"""))
        assertEquals(
            Condition.BLOWING_SNOW,
            weatherWindow("""[{"weather":"blowing_snow","attributes":[]}]""", Condition.SNOW),
        )
        assertEquals(
            Condition.THUNDERSTORM,
            weatherWindow("""[{"weather":"thunderstorms","attributes":[]}]""", Condition.CLOUDY),
        )
        assertEquals(
            Condition.CLEAR_DAY,
            weatherWindow("""[{"weather":"water_spouts","attributes":[]}]"""),
        )
    }

    @Test
    fun tornado_attribute_wins() {
        val weather = """[{"weather":"thunderstorms","attributes":["tornadoes"]}]"""
        assertEquals(Condition.TORNADO, weatherWindow(weather, Condition.RAIN))
    }

    @Test
    fun frost_and_volcanic_ash_are_ignored() {
        assertEquals(
            Condition.CLEAR_DAY,
            weatherWindow(
                """[{"weather":"frost","attributes":[]},{"weather":"volcanic_ash","attributes":[]}]""",
            ),
        )
    }

    @Test
    fun blowing_snow_with_high_gust_is_blizzard() {
        val gridpoint = parseGridpoint(
            grid(
                weather = weatherSeries(
                    "2026-12-16T17:00:00+00:00/PT2H" to """[{"weather":"blowing_snow","attributes":[]}]""",
                ),
                windGust = numberSeries(
                    "wmoUnit:km_h-1",
                    "2026-12-16T17:00:00+00:00/PT2H" to "60.0",
                ),
            ),
        )!!
        assertEquals(Condition.BLIZZARD, gridpoint.upgrade(Condition.CLEAR_DAY, from, to))
    }

    @Test
    fun blowing_snow_with_non_overlapping_high_gust_stays_blowing_snow() {
        val windowFrom = Instant.parse("2026-12-16T17:00:00Z")
        val windowTo = Instant.parse("2026-12-16T19:00:00Z")
        val gridpoint = parseGridpoint(
            grid(
                weather = weatherSeries(
                    "2026-12-16T17:00:00+00:00/PT1H" to """[{"weather":"blowing_snow","attributes":[]}]""",
                ),
                windGust = numberSeries(
                    "wmoUnit:km_h-1",
                    "2026-12-16T18:00:00+00:00/PT1H" to "60.0",
                ),
            ),
        )!!
        assertEquals(Condition.BLOWING_SNOW, gridpoint.upgrade(Condition.CLEAR_DAY, windowFrom, windowTo))
    }

    @Test
    fun blowing_snow_with_high_gust_outside_window_stays_blowing_snow() {
        val windowFrom = Instant.parse("2026-12-16T17:00:00Z")
        val windowTo = Instant.parse("2026-12-16T18:00:00Z")
        val gridpoint = parseGridpoint(
            grid(
                weather = weatherSeries(
                    "2026-12-16T16:00:00+00:00/PT3H" to """[{"weather":"blowing_snow","attributes":[]}]""",
                ),
                windGust = numberSeries(
                    "wmoUnit:km_h-1",
                    "2026-12-16T16:00:00+00:00/PT1H" to "60.0",
                ),
            ),
        )!!
        assertEquals(Condition.BLOWING_SNOW, gridpoint.upgrade(Condition.CLEAR_DAY, windowFrom, windowTo))
    }

    @Test
    fun blowing_snow_with_moderate_gust_stays_blowing_snow() {
        val gridpoint = parseGridpoint(
            grid(
                weather = weatherSeries(
                    "2026-12-16T17:00:00+00:00/PT2H" to """[{"weather":"blowing_snow","attributes":[]}]""",
                ),
                windGust = numberSeries(
                    "wmoUnit:km_h-1",
                    "2026-12-16T17:00:00+00:00/PT2H" to "50.0",
                ),
            ),
        )!!
        assertEquals(Condition.BLOWING_SNOW, gridpoint.upgrade(Condition.CLEAR_DAY, from, to))
    }

    @Test
    fun concurrent_entries_use_higher_ranked() {
        val weather = """[
            {"weather":"rain","attributes":[]},
            {"weather":"thunderstorms","attributes":[]}
        ]"""
        assertEquals(Condition.THUNDERSTORM, weatherWindow(weather))
    }

    @Test
    fun empty_or_null_weather_changes_nothing() {
        assertEquals(Condition.CLEAR_DAY, weatherWindow("""[]"""))
        assertEquals(Condition.CLEAR_DAY, weatherWindow("""[{"weather":null,"attributes":[]}]"""))
    }

    @Test
    fun applies_specials_from_heat_index_wind_chill_and_wind() {
        val hot = parseGridpoint(
            grid(
                heatIndex = numberSeries(
                    "wmoUnit:degC",
                    "2026-12-16T17:00:00+00:00/PT2H" to "40.0",
                ),
            ),
        )!!
        assertEquals(Condition.HOT, hot.upgrade(Condition.CLEAR_DAY, from, to))

        val cold = parseGridpoint(
            grid(
                windChill = numberSeries(
                    "wmoUnit:degC",
                    "2026-12-16T17:00:00+00:00/PT2H" to "-15.0",
                ),
            ),
        )!!
        assertEquals(Condition.COLD, cold.upgrade(Condition.CLEAR_DAY, from, to))

        val windy = parseGridpoint(
            grid(
                windSpeed = numberSeries(
                    "wmoUnit:km_h-1",
                    "2026-12-16T17:00:00+00:00/PT2H" to "45.0",
                ),
            ),
        )!!
        assertEquals(Condition.WIND, windy.upgrade(Condition.CLEAR_DAY, from, to))
    }

    private fun chilled(validTime: String) =
        parseGridpoint(grid(windChill = numberSeries("wmoUnit:degC", validTime to "-15.0")))!!

    @Test
    fun cold_needs_at_least_half_of_the_window() {
        val fourHours = from.plusSeconds(4 * 3600)
        assertEquals(
            Condition.CLEAR_DAY,
            chilled("2026-12-16T17:00:00+00:00/PT1H").upgrade(Condition.CLEAR_DAY, from, fourHours),
        )
        assertEquals(
            Condition.COLD,
            chilled("2026-12-16T17:00:00+00:00/PT2H").upgrade(Condition.CLEAR_DAY, from, fourHours),
        )
    }

    @Test
    fun cold_counts_only_the_hours_still_ahead() {
        val gridpoint = chilled("2026-12-16T17:00:00+00:00/PT2H")
        val fourHours = from.plusSeconds(4 * 3600)
        val twoHoursIn = from.plusSeconds(2 * 3600)
        assertEquals(Condition.CLEAR_DAY, gridpoint.upgrade(Condition.CLEAR_DAY, from, fourHours, coldFrom = twoHoursIn))
    }

    @Test
    fun null_series_and_unknown_units_are_skipped() {
        val gridpoint = parseGridpoint(
            grid(
                windSpeed = """{"uom":"wmoUnit:km_h-1","values":null}""",
                windGust = numberSeries(
                    "wmoUnit:mph",
                    "2026-12-16T17:00:00+00:00/PT2H" to "60.0",
                ),
                heatIndex = numberSeries(
                    "wmoUnit:degC",
                    "2026-12-16T17:00:00+00:00/PT2H" to "null",
                ),
            ),
        )!!
        assertEquals(Condition.CLEAR_DAY, gridpoint.upgrade(Condition.CLEAR_DAY, from, to))
    }

    @Test
    fun every_condition_is_produced() {
        val phrases = listOf(
            "Sunny" to true,
            "Clear" to false,
            "Mostly Sunny" to true,
            "Mostly Clear" to false,
            "Cloudy" to true,
            "Fog" to true,
            "Haze" to true,
            "Smoke" to true,
            "Blowing Dust" to true,
            "Drizzle" to true,
            "Rain" to true,
            "Rain Showers" to true,
            "Thunderstorms" to true,
            "Hail" to true,
            "Freezing Rain" to true,
            "Sleet" to true,
            "Snow" to true,
        )
        val produced = mutableSetOf<Condition>()
        phrases.forEach { (phrase, day) -> produced += conditionOf(phrase, day) }

        val cases = listOf(
            """[{"weather":"smoke","attributes":[]}]""" to Condition.CLEAR_DAY,
            """[{"weather":"blowing_dust","attributes":[]}]""" to Condition.CLEAR_DAY,
            """[{"weather":"blowing_snow","attributes":[]}]""" to Condition.SNOW,
            """[{"weather":"sleet","attributes":[]}]""" to Condition.CLEAR_DAY,
            """[{"weather":"hail","attributes":[]}]""" to Condition.CLEAR_DAY,
            """[{"weather":"rain_showers","attributes":[]}]""" to Condition.CLEAR_DAY,
            """[{"weather":"thunderstorms","attributes":["tornadoes"]}]""" to Condition.CLEAR_DAY,
        )
        cases.forEach { (weather, base) -> produced += weatherWindow(weather, base) }

        val blizzard = parseGridpoint(
            grid(
                weather = weatherSeries(
                    "2026-12-16T17:00:00+00:00/PT2H" to """[{"weather":"blowing_snow","attributes":[]}]""",
                ),
                windGust = numberSeries(
                    "wmoUnit:km_h-1",
                    "2026-12-16T17:00:00+00:00/PT2H" to "60.0",
                ),
            ),
        )!!
        produced += blizzard.upgrade(Condition.CLEAR_DAY, from, to)

        produced += deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = 40.0, windKmh = null, gustKmh = null)
        produced += deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = -15.0, windKmh = null, gustKmh = null)
        produced += deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = null, windKmh = 45.0, gustKmh = null)

        assertEquals(Condition.entries.toSet(), produced)
    }

    @Test
    fun parses_temperature_feels_like_sky_humidity_and_precip_series() {
        val json = """{"properties":{
            "temperature":${numberSeries("wmoUnit:degC", "2026-12-16T17:00:00+00:00/PT3H" to "4.5")},
            "apparentTemperature":${numberSeries("wmoUnit:degC", "2026-12-16T17:00:00+00:00/PT3H" to "1.5")},
            "skyCover":${numberSeries("wmoUnit:percent", "2026-12-16T17:00:00+00:00/PT3H" to "80")},
            "relativeHumidity":${numberSeries("wmoUnit:percent", "2026-12-16T17:00:00+00:00/PT3H" to "65")},
            "probabilityOfPrecipitation":${numberSeries("wmoUnit:percent", "2026-12-16T17:00:00+00:00/PT3H" to "30")}
        }}"""
        val grid = parseGridpoint(json)!!

        assertEquals(4.5, grid.temperature.single().value, 0.0)
        assertEquals(1.5, grid.apparentTemperature.single().value, 0.0)
        assertEquals(80.0, grid.skyCover.single().value, 0.0)
        assertEquals(65.0, grid.relativeHumidity.single().value, 0.0)
        assertEquals(30.0, grid.precipChance.single().value, 0.0)
        assertEquals(Instant.parse("2026-12-16T20:00:00Z"), grid.temperature.single().end)
    }

    @Test
    fun a_series_with_an_unexpected_unit_is_absent() {
        val json = """{"properties":{
            "temperature":${numberSeries("wmoUnit:degF", "2026-12-16T17:00:00+00:00/PT3H" to "40")}
        }}"""

        assertEquals(emptyList<Any>(), parseGridpoint(json)!!.temperature.toList())
    }
}
