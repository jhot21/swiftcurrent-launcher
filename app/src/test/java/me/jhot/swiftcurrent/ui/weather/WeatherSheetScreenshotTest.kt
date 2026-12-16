package me.jhot.swiftcurrent.ui.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import me.jhot.swiftcurrent.weather.PeriodGraph
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId

/** The forecast sheet's pieces in the states they have, so a change to any of them shows up. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class WeatherSheetScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("America/Chicago")

    private class Scene(val label: String, val graph: PeriodGraph, val fontScale: Float = 1f)

    private fun graph(
        hours: Int,
        start: String,
        temperature: (Int) -> Double? = { null },
        feelsLike: (Int) -> Double? = { null },
        wind: (Int) -> Double? = { null },
        gust: (Int) -> Double? = { null },
        precip: (Int) -> Int? = { null },
        sky: (Int) -> Int? = { null },
        humidity: (Int) -> Int? = { null },
        units: Pair<TempUnit, WindUnit> = TempUnit.F to WindUnit.MPH,
    ): PeriodGraph {
        val from = Instant.parse(start)
        fun <T> series(f: (Int) -> T?) = List(hours) { f(it) }
        return PeriodGraph(
            from, from.plusSeconds(hours * 3600L),
            series(temperature), series(feelsLike), series(wind), series(gust), series(precip), series(sky), series(humidity),
            units.first, units.second,
        )
    }

    private val night = graph(
        hours = 12,
        start = "2026-12-16T23:00:00Z",
        temperature = { 38.0 - it * 0.8 },
        feelsLike = { 33.0 - it * 0.9 },
        wind = { 12.0 + (it % 4) * 2 },
        gust = { if (it in 2..8) 22.0 + it else null },
        precip = { listOf(10, 20, 40, 70, 80, 60, 30, 20, 10, 10, 0, 0)[it] },
        sky = { 60 + it * 3 },
        humidity = { 75 + it },
    )

    private val calmDay = graph(
        hours = 12,
        start = "2026-12-17T13:00:00Z",
        temperature = { 52.0 + it * 1.5 },
        feelsLike = { 52.0 + it * 1.5 },
        wind = { 3.0 + it % 3 },
        precip = { 0 },
        sky = { 20 },
        humidity = { 55 - it },
    )

    // One hour of gust is common in NWS data; it has to show as a dot, not vanish.
    private val oneHourGust = graph(
        hours = 12,
        start = "2026-12-17T13:00:00Z",
        wind = { 8.0 + it % 2 },
        gust = { if (it == 4) 24.0 else null },
    )

    private val temperatureOnly = graph(hours = 12, start = "2026-12-17T13:00:00Z", temperature = { 40.0 + it })

    private val metric = graph(
        hours = 12,
        start = "2026-12-16T23:00:00Z",
        temperature = { 3.0 - it * 0.4 },
        feelsLike = { 0.0 - it * 0.5 },
        wind = { 20.0 + (it % 4) * 3 },
        gust = { if (it in 2..8) 35.0 + it else null },
        precip = { listOf(10, 20, 40, 70, 80, 60, 30, 20, 10, 10, 0, 0)[it] },
        sky = { 60 + it * 3 },
        humidity = { 75 + it },
        units = TempUnit.C to WindUnit.KMH,
    )

    @Test
    fun weatherGraph_gallery() = gallery(
        "weatherGraph_gallery",
        Scene("night with gusts and rain", night),
        Scene("calm day", calmDay),
    )

    @Test
    fun weatherGraph_gallery_variants() = gallery(
        "weatherGraph_gallery_variants",
        Scene("metric", metric),
        Scene("one-hour gust", oneHourGust),
        Scene("temperature only", temperatureOnly),
    )

    @Test
    fun weatherGraph_gallery_large() = gallery(
        "weatherGraph_gallery_large",
        Scene("font scale 2.0", night, fontScale = 2f),
    )

    private fun gallery(name: String, vararg scenes: Scene) {
        compose.setContent {
            Column(Modifier.fillMaxSize().background(Tokens.black).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                scenes.forEach { scene ->
                    AppText(scene.label, AppType.caption, color = Tokens.dimText)
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, scene.fontScale)) {
                        PeriodGraphView(scene.graph, zone)
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }
}
