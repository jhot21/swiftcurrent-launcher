package me.jhot.swiftcurrent.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.WeatherGlyph
import me.jhot.swiftcurrent.weather.HomeWeather
import me.jhot.swiftcurrent.weather.HomeWind
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The clock block with weather beside it in every state the readout has, so a change to any of them shows up. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class HomeWeatherScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun w(
        glyph: WeatherGlyph = WeatherGlyph.PARTLY_CLOUDY_DAY,
        temp: Int = 72,
        wind: HomeWind? = HomeWind(8, WindUnit.MPH, toDegrees = 45.0),
        stale: Boolean = false,
    ) = HomeWeather(glyph, temp, TempUnit.F, wind, stale)

    private class Scene(val label: String, val weather: HomeWeather?, val clock: String = "8:01", val widthDp: Int = 411, val fontScale: Float = 1f)

    @Test
    fun homeWeather_gallery() = gallery(
        "homeWeather_gallery",
        Scene("no weather", null),
        Scene("temperature and wind", w()),
        Scene("windy, no arrow", w(glyph = WeatherGlyph.WIND, wind = HomeWind(24, WindUnit.MPH, toDegrees = null))),
        Scene("calm", w(glyph = WeatherGlyph.CLEAR_DAY, wind = HomeWind(0, WindUnit.MPH, toDegrees = null))),
        Scene("stale", w(stale = true)),
        Scene("wide clock 10:42", w(glyph = WeatherGlyph.SNOW, temp = 28), clock = "10:42"),
    )

    @Test
    fun homeWeather_gallery_tight() = gallery(
        "homeWeather_gallery_tight",
        Scene("8:01 on 380dp", w(glyph = WeatherGlyph.WIND, wind = HomeWind(20, WindUnit.MPH, toDegrees = 45.0)), widthDp = 380),
        Scene("no wind", w(wind = null)),
        Scene("narrow 320dp, 10:42", w(glyph = WeatherGlyph.RAIN), clock = "10:42", widthDp = 320),
        Scene("font scale 2.0, 8:01", w(glyph = WeatherGlyph.RAIN), fontScale = 2f),
    )

    private fun gallery(name: String, vararg scenes: Scene) {
        compose.setContent {
            Column(Modifier.fillMaxSize().background(Tokens.background).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                scenes.forEach { scene ->
                    AppText(scene.label, AppType.caption, color = Tokens.dimText)
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, scene.fontScale)) {
                        Box(Modifier.width(scene.widthDp.dp).height(if (scene.fontScale > 1f) 215.dp else 135.dp)) {
                            HomeScreen(
                                HomeUiState(clock = scene.clock, date = "Tue, Dec 15", nextEvent = null, favorites = emptyList(), anyStored = true, weather = scene.weather),
                                onClock = {}, onAgenda = {}, onItem = {},
                                insets = WindowInsets(top = 0.dp, bottom = 0.dp),
                                bottomGapDp = 0f,
                            )
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }
}
