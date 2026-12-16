package me.jhot.swiftcurrent.ui.design

import me.jhot.swiftcurrent.weather.Condition
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherGlyphMappingTest {
    @Test
    fun every_condition_has_the_glyph_the_spec_names() {
        val expected = mapOf(
            Condition.CLEAR_DAY to WeatherGlyph.CLEAR_DAY,
            Condition.CLEAR_NIGHT to WeatherGlyph.CLEAR_NIGHT,
            Condition.PARTLY_CLOUDY_DAY to WeatherGlyph.PARTLY_CLOUDY_DAY,
            Condition.PARTLY_CLOUDY_NIGHT to WeatherGlyph.PARTLY_CLOUDY_NIGHT,
            Condition.CLOUDY to WeatherGlyph.CLOUDY,
            Condition.FOG to WeatherGlyph.FOG,
            Condition.HAZE to WeatherGlyph.SMOKE,
            Condition.SMOKE to WeatherGlyph.SMOKE,
            Condition.DUST to WeatherGlyph.SMOKE,
            Condition.DRIZZLE to WeatherGlyph.RAIN,
            Condition.RAIN to WeatherGlyph.RAIN,
            Condition.SHOWERS to WeatherGlyph.SHOWERS,
            Condition.THUNDERSTORM to WeatherGlyph.THUNDERSTORM,
            Condition.HAIL to WeatherGlyph.THUNDERSTORM,
            Condition.FREEZING_RAIN to WeatherGlyph.SNOW,
            Condition.SLEET to WeatherGlyph.SNOW,
            Condition.SNOW to WeatherGlyph.SNOW,
            Condition.BLOWING_SNOW to WeatherGlyph.BLIZZARD,
            Condition.BLIZZARD to WeatherGlyph.BLIZZARD,
            Condition.WIND to WeatherGlyph.WIND,
            Condition.HOT to WeatherGlyph.HOT,
            Condition.COLD to WeatherGlyph.COLD,
            Condition.TORNADO to WeatherGlyph.WIND,
        )
        // A condition missing from the table above would pass silently, so pin the table's size too.
        assertEquals(Condition.entries.toSet(), expected.keys)
        expected.forEach { (condition, glyph) -> assertEquals(condition.name, glyph, condition.glyph()) }
    }

    @Test
    fun every_glyph_is_used() {
        assertEquals(WeatherGlyph.entries.toSet(), Condition.entries.map { it.glyph() }.toSet())
    }

    @Test
    fun glyph_order_is_pinned() {
        // The gallery draws glyphs in enum order, so a reorder would silently reshuffle its baseline.
        assertEquals(
            listOf(
                "CLEAR_DAY", "CLEAR_NIGHT", "PARTLY_CLOUDY_DAY", "PARTLY_CLOUDY_NIGHT", "CLOUDY",
                "FOG", "SMOKE", "RAIN", "SHOWERS", "THUNDERSTORM", "SNOW", "BLIZZARD", "WIND", "HOT", "COLD",
            ),
            WeatherGlyph.entries.map { it.name },
        )
    }
}
