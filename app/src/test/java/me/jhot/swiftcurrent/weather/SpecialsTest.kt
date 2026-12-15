package me.jhot.swiftcurrent.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class SpecialsTest {
    @Test
    fun hot_when_feels_like_at_threshold_and_sky_condition() {
        assertEquals(Condition.HOT, deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = 37.8, windKmh = null, gustKmh = null))
    }

    @Test
    fun cold_when_feels_like_at_threshold() {
        assertEquals(Condition.COLD, deriveSpecials(Condition.CLOUDY, feelsLikeC = -12.2, windKmh = null, gustKmh = null))
    }

    @Test
    fun precipitation_is_never_replaced() {
        assertEquals(Condition.RAIN, deriveSpecials(Condition.RAIN, feelsLikeC = 40.0, windKmh = 60.0, gustKmh = 80.0))
        assertEquals(Condition.SNOW, deriveSpecials(Condition.SNOW, feelsLikeC = -20.0, windKmh = 60.0, gustKmh = 80.0))
    }

    @Test
    fun wind_from_sustained_or_gust() {
        assertEquals(Condition.WIND, deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = null, windKmh = 40.0, gustKmh = null))
        assertEquals(Condition.WIND, deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = null, windKmh = null, gustKmh = 56.0))
        assertEquals(
            Condition.CLEAR_DAY,
            deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = null, windKmh = 39.9, gustKmh = 55.9),
        )
    }

    @Test
    fun nulls_change_nothing() {
        assertEquals(Condition.CLEAR_DAY, deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = null, windKmh = null, gustKmh = null))
    }

    @Test
    fun hot_beats_wind() {
        assertEquals(Condition.HOT, deriveSpecials(Condition.CLEAR_DAY, feelsLikeC = 38.0, windKmh = 50.0, gustKmh = 70.0))
    }

    @Test
    fun fog_is_never_replaced() {
        assertEquals(Condition.FOG, deriveSpecials(Condition.FOG, feelsLikeC = 40.0, windKmh = 60.0, gustKmh = 80.0))
    }
}
