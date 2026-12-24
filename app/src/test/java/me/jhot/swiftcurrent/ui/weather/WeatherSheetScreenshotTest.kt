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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.glyph
import me.jhot.swiftcurrent.weather.Condition
import me.jhot.swiftcurrent.weather.ForecastRow
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.Period
import me.jhot.swiftcurrent.weather.PeriodGraph
import me.jhot.swiftcurrent.weather.PeriodLabel
import me.jhot.swiftcurrent.weather.TempUnit
import me.jhot.swiftcurrent.weather.Units
import me.jhot.swiftcurrent.weather.WindUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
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

    private class Scene(val label: String, val graph: PeriodGraph, val fontScale: Float = 1f, val selection: Float? = null)

    private fun graph(
        hours: Int,
        start: String,
        end: String? = null,
        temperature: (Int) -> Double? = { null },
        feelsLike: (Int) -> Double? = { null },
        wind: (Int) -> Double? = { null },
        gust: (Int) -> Double? = { null },
        precip: (Int) -> Int? = { null },
        sky: (Int) -> Int? = { null },
        humidity: (Int) -> Int? = { null },
        units: Pair<TempUnit, WindUnit> = TempUnit.F to WindUnit.MPH,
        periodEnd: String? = null,
    ): PeriodGraph {
        val from = Instant.parse(start)
        fun <T> series(f: (Int) -> T?) = List(hours) { f(it) }
        return PeriodGraph(
            from, end?.let { Instant.parse(it) } ?: from.plusSeconds(hours * 3600L),
            series(temperature), series(feelsLike), series(wind), series(gust), series(precip), series(sky), series(humidity),
            units.first, units.second, periodEnd?.let { Instant.parse(it) },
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

    // The period in progress, opened at 17:50: the first hour is clipped to ten minutes.
    private val inProgress = graph(
        hours = 13,
        start = "2026-12-16T23:50:00Z",
        end = "2026-12-17T12:00:00Z",
        temperature = { 38.0 - it * 0.8 },
        feelsLike = { 33.0 - it * 0.9 },
        wind = { 12.0 + (it % 4) * 2 },
        precip = { listOf(10, 20, 40, 70, 80, 60, 30, 20, 10, 10, 0, 0, 0)[it] },
        sky = { 60 + it * 3 },
    )

    // The last ten minutes of a period: a single sample that must still be on the canvas.
    private val lastTenMinutes = graph(
        hours = 1,
        start = "2026-12-17T11:50:00Z",
        end = "2026-12-17T12:00:00Z",
        temperature = { 31.0 },
        wind = { 6.0 },
        precip = { 30 },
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

    // Under an hour of the night left: the window runs on into the next day, with a line where the night ends.
    private val pastThePeriod = graph(
        hours = 12,
        start = "2026-12-17T11:15:00Z",
        end = "2026-12-17T23:15:00Z",
        temperature = { 28.0 + it * 1.4 },
        precip = { if (it < 4) 20 else 0 },
        periodEnd = "2026-12-17T12:00:00Z",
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
    fun weatherGraph_gallery_clipped() = gallery(
        "weatherGraph_gallery_clipped",
        Scene("in progress, opened at 17:50", inProgress),
        Scene("last ten minutes of a period", lastTenMinutes),
    )

    @Test
    fun weatherGraph_gallery_past_period() = gallery(
        "weatherGraph_gallery_past_period",
        Scene("45 minutes left, running into the next period", pastThePeriod),
    )

    @Test
    fun weatherGraph_gallery_large() = gallery(
        "weatherGraph_gallery_large",
        Scene("font scale 2.0", night, fontScale = 2f),
    )

    // A picked point: the dots, the bright rain bar and the readouts, with the long metric captions and the largest font.
    @Test
    fun weatherGraph_gallery_picked() = gallery(
        "weatherGraph_gallery_picked",
        Scene("picked, mph", night, selection = 0.45f),
        Scene("picked at the start, metric", metric, selection = 0f),
        Scene("picked in a clipped window", inProgress, selection = 0.97f),
    )

    @Test
    fun weatherGraph_gallery_picked_large() = gallery(
        "weatherGraph_gallery_picked_large",
        Scene("font scale 2.0, km/h", metric, fontScale = 2f, selection = 0.6f),
    )

    private val now = Instant.parse("2026-12-16T15:00:00Z")
    private val fahrenheit = Units(TempUnit.F, WindUnit.MPH)
    private val celsius = Units(TempUnit.C, WindUnit.KMH)

    private fun period(startHour: Int, day: Boolean, condition: Condition, text: String?) = Period(
        now.plusSeconds(startHour * 3600L), now.plusSeconds((startHour + 12) * 3600L), day, 5.0, condition, text, null, null, null,
    )

    private fun row(key: String, label: PeriodLabel, temp: Int, unit: TempUnit, startHour: Int, condition: Condition, text: String?): ForecastRow {
        val day = startHour % 24 == 0
        return ForecastRow(key, label, day, temp, unit, condition, condition.glyph(), text, period(startHour, day, condition, text))
    }

    private fun rows(unit: TempUnit = TempUnit.F) = listOf(
        row("a", PeriodLabel.Today, if (unit == TempUnit.F) 42 else 6, unit, 0, Condition.PARTLY_CLOUDY_DAY, "Partly sunny, with a high near 42. Northwest wind 10 to 15 mph, with gusts as high as 25 mph."),
        row("b", PeriodLabel.Tonight, if (unit == TempUnit.F) 19 else -7, unit, 12, Condition.SNOW, "A chance of snow showers before midnight, then mostly cloudy, with a low around 19."),
        row("c", PeriodLabel.Weekday(DayOfWeek.THURSDAY, night = false), if (unit == TempUnit.F) 31 else -1, unit, 24, Condition.CLOUDY, null),
        row("d", PeriodLabel.Weekday(DayOfWeek.THURSDAY, night = true), if (unit == TempUnit.F) 22 else -6, unit, 36, Condition.FREEZING_RAIN, "Freezing rain likely."),
    )

    private val hourly = ForecastSeries(
        version = 1, fetchedAt = now, start = now,
        temperatureC = List(72) { 6.0 - it * 0.15 }, feelsLikeC = List(72) { 3.0 - it * 0.15 },
        windKmh = List(72) { 16.0 + it % 5 }, gustKmh = List(72) { if (it % 7 < 3) 35.0 else null },
        precipChancePercent = List(72) { (it * 5) % 80 }, skyCoverPercent = List(72) { 40 + it % 30 },
        humidityPercent = List(72) { 60 + it % 20 },
    )

    private fun sheet(
        name: String,
        rows: List<ForecastRow> = rows(),
        units: Units = fahrenheit,
        updatedAt: Instant? = null,
        fontScale: Float = 1f,
        open: String? = null,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                WeatherSheet(rows, units, now, zone, SeriesLoad.Loaded(hourly), updatedAt, onDismiss = {})
            }
        }
        if (open != null) compose.onNodeWithTag("weather-row-$open").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }

    @Test
    fun weatherSheet_gallery() = sheet("weatherSheet_gallery")

    @Test
    fun weatherSheet_gallery_expanded() = sheet("weatherSheet_gallery_expanded", open = "b")

    @Test
    fun weatherSheet_gallery_stale() = sheet("weatherSheet_gallery_stale", updatedAt = Instant.parse("2026-12-16T09:30:00Z"))

    @Test
    fun weatherSheet_gallery_empty() = sheet("weatherSheet_gallery_empty", rows = emptyList())

    @Test
    @Config(qualifiers = "de-rDE-w411dp-h891dp-xxhdpi")
    fun weatherSheet_gallery_metric() = sheet("weatherSheet_gallery_metric", rows = rows(TempUnit.C), units = celsius, updatedAt = Instant.parse("2026-12-16T09:30:00Z"))

    @Test
    fun weatherSheet_gallery_large() = sheet("weatherSheet_gallery_large", fontScale = 2f, open = "a")

    private fun gallery(name: String, vararg scenes: Scene) {
        compose.setContent {
            Column(Modifier.fillMaxSize().background(Tokens.background).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                scenes.forEach { scene ->
                    AppText(scene.label, AppType.caption, color = Tokens.dimText)
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, scene.fontScale)) {
                        PeriodGraphView(scene.graph, zone, selection = scene.selection)
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/$name.png")
    }
}
