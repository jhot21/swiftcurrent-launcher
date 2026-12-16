package me.jhot.swiftcurrent.shell.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.jhot.swiftcurrent.ui.weather.SeriesLoad
import me.jhot.swiftcurrent.ui.weather.WeatherSheet
import me.jhot.swiftcurrent.weather.Forecast
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.Units
import me.jhot.swiftcurrent.weather.WeatherState
import me.jhot.swiftcurrent.weather.forecastRows
import java.time.Instant

/**
 * The forecast sheet over Home. [now] is fixed by the caller when the sheet opens; the zone is the forecast's own.
 * The graph series loads after the rows are up, and opening the sheet never asks for a fresh forecast.
 */
@Composable
internal fun WeatherOverlay(
    state: WeatherState.Showing,
    units: Units,
    now: Instant,
    loadSeries: suspend (Forecast) -> ForecastSeries?,
    onDismiss: () -> Unit,
) {
    val forecast = state.forecast
    var series by remember(forecast.fetchedAt) { mutableStateOf<SeriesLoad>(SeriesLoad.Loading) }
    LaunchedEffect(forecast.fetchedAt) {
        series = loadSeries(forecast)?.let { SeriesLoad.Loaded(it) } ?: SeriesLoad.Absent
    }
    val rows = remember(forecast, now, units) { forecastRows(forecast, now, units) }
    WeatherSheet(
        rows = rows,
        units = units,
        now = now,
        zone = forecast.zone,
        series = series,
        updatedAt = forecast.fetchedAt.takeIf { state.stale },
        onDismiss = onDismiss,
    )
}
