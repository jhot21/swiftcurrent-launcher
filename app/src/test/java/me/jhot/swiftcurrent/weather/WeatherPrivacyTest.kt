package me.jhot.swiftcurrent.weather

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WeatherPrivacyTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()
    private val readme = File("../README.md").readText()

    @Test
    fun the_internet_permission_comment_names_the_weather_host() {
        val beforeInternet = manifest.substringBefore("android.permission.INTERNET")
        val comment = beforeInternet.substringAfterLast("<!--").substringBeforeLast("-->")
        assertTrue(comment.contains("api.weather.gov"))
        assertTrue(comment.contains("switched on", ignoreCase = true))
    }

    @Test
    fun the_readme_privacy_section_names_the_weather_host_and_says_it_is_off_until_switched_on() {
        val privacy = readme.substringAfter("## Privacy").substringBefore("\n## ")
        assertTrue(privacy.contains("api.weather.gov"))
        assertTrue(privacy.contains("off until", ignoreCase = true))
        assertTrue(privacy.contains("switched on", ignoreCase = true))
    }

    @Test
    fun the_settings_text_names_the_host_says_the_location_is_rounded_and_off_means_nothing_is_sent() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val text = Regex("""<string name="settings_weather_show_desc">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .find(strings)?.groupValues?.get(1) ?: error("settings_weather_show_desc is missing")
        assertTrue(text.contains("api.weather.gov"))
        assertTrue(text.contains("rounded", ignoreCase = true))
        assertTrue(text.contains("Nothing is sent while this is off"))
    }

    @Test
    fun the_settings_text_says_the_forecast_opens_from_home_not_the_agenda() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val text = Regex("""<string name="settings_weather_show_desc">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .find(strings)?.groupValues?.get(1) ?: error("settings_weather_show_desc is missing")
        assertTrue(text.contains("forecast sheet"))
        assertFalse(text.contains("agenda", ignoreCase = true))
    }
}
