package me.jhot.swiftcurrent.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class NwsPhrasesTest {
    private fun assertCondition(expected: Condition, text: String, day: Boolean = true) {
        assertEquals(text, expected, conditionOf(text, day))
    }

    @Test
    fun maps_clear_and_sky_phrases_by_phrase_and_time_of_day() {
        assertCondition(Condition.CLEAR_DAY, "Sunny")
        assertCondition(Condition.CLEAR_NIGHT, "Clear", day = false)
        assertCondition(Condition.PARTLY_CLOUDY_DAY, "Mostly Sunny")
        assertCondition(Condition.PARTLY_CLOUDY_DAY, "Partly Sunny")
        assertCondition(Condition.PARTLY_CLOUDY_NIGHT, "Mostly Clear", day = false)
        assertCondition(Condition.PARTLY_CLOUDY_NIGHT, "Partly Cloudy", day = false)
        assertCondition(Condition.CLOUDY, "Mostly Cloudy")
        assertCondition(Condition.CLOUDY, "Cloudy")
    }

    @Test
    fun maps_storms_showers_and_rain() {
        assertCondition(Condition.THUNDERSTORM, "Chance Showers And Thunderstorms")
        assertCondition(Condition.SHOWERS, "Rain Showers")
        assertCondition(Condition.SHOWERS, "Showers")
        assertCondition(Condition.RAIN, "Light Rain")
        assertCondition(Condition.RAIN, "Rain")
        assertCondition(Condition.FREEZING_RAIN, "Freezing Rain")
    }

    @Test
    fun maps_snow_fog_and_obscuration() {
        assertCondition(Condition.SNOW, "Slight Chance Light Snow")
        assertCondition(Condition.SNOW, "Snow Showers")
        assertCondition(Condition.BLOWING_SNOW, "Blowing Snow")
        assertCondition(Condition.BLIZZARD, "Blizzard")
        assertCondition(Condition.FOG, "Patchy Fog")
        assertCondition(Condition.FOG, "Areas Of Fog")
        assertCondition(Condition.SMOKE, "Patchy Smoke")
        assertCondition(Condition.HAZE, "Haze")
        assertCondition(Condition.DUST, "Blowing Dust")
    }

    @Test
    fun maps_wintry_mix_and_other_weather() {
        assertCondition(Condition.SLEET, "Wintry Mix")
        assertCondition(Condition.SLEET, "Sleet")
        assertCondition(Condition.HAIL, "Hail")
        assertCondition(Condition.DRIZZLE, "Drizzle")
        assertCondition(Condition.WIND, "Windy")
        assertCondition(Condition.WIND, "Breezy")
        assertCondition(Condition.TORNADO, "Tornado")
        assertCondition(Condition.HOT, "Hot")
        assertCondition(Condition.COLD, "Cold")
    }

    @Test
    fun unknown_text_falls_back_to_cloudy_and_matching_ignores_case() {
        assertCondition(Condition.CLOUDY, "Zzz")
        assertCondition(Condition.THUNDERSTORM, "chance SHOWERS and thunderstorms")
        assertCondition(Condition.FREEZING_RAIN, "FREEZING RAIN")
    }
}
