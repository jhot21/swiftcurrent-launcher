package me.jhot.swiftcurrent.ui.weather

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.LazySheetScaffold
import me.jhot.swiftcurrent.ui.design.SheetReveal
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.design.weatherGlyph
import me.jhot.swiftcurrent.weather.Condition
import me.jhot.swiftcurrent.weather.ForecastRow
import me.jhot.swiftcurrent.weather.ForecastSeries
import me.jhot.swiftcurrent.weather.PeriodLabel
import me.jhot.swiftcurrent.weather.Units
import me.jhot.swiftcurrent.weather.periodGraph
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** Whether the hourly series behind the graphs has arrived: still loading, known to be missing, or here. */
sealed interface SeriesLoad {
    data object Loading : SeriesLoad

    data object Absent : SeriesLoad

    data class Loaded(val series: ForecastSeries) : SeriesLoad
}

private val GLYPH_DP = 40.dp
private val GLYPH_STROKE = 2.dp

/**
 * The forecast by period, one row each; a tap opens the row's graph and closes any other. [updatedAt] is set only
 * when the forecast is stale, so a fresh one shows no subtitle.
 */
@Composable
fun WeatherSheet(
    rows: List<ForecastRow>,
    units: Units,
    now: Instant,
    zone: ZoneId,
    series: SeriesLoad,
    updatedAt: Instant?,
    onDismiss: () -> Unit,
) {
    val locale = LocalLocale.current.platformLocale
    // The key, not the row, so a rotation keeps the open row.
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    // The point picked on the open row's graph. It lives here, not in the graph, so scrolling the row off screen
    // keeps it; any open or close of a row clears it.
    var picked by rememberSaveable { mutableStateOf<Float?>(null) }
    val use24h = DateFormat.is24HourFormat(LocalContext.current)
    val timeFormat = remember(locale, zone, use24h) {
        DateTimeFormatter.ofPattern(timePattern(locale, use24h, minutes = true), locale).withZone(zone)
    }
    val openIndex = rows.indexOfFirst { it.key == openKey }
    val reveal = if (openIndex < 0) null else SheetReveal(rows[openIndex].key, openIndex)
    val updated = updatedAt?.let { timeFormat.format(it) }
    val hint = when {
        rows.isEmpty() -> updated?.let { stringResource(R.string.weather_updated, it) }
        updated != null -> stringResource(R.string.weather_updated_hint, updated)
        else -> stringResource(R.string.weather_hint)
    }
    LazySheetScaffold(
        title = stringResource(R.string.weather_title),
        onDismiss = onDismiss,
        subtitle = hint,
        expanded = reveal != null,
        reveal = reveal,
        onBack = if (reveal == null) {
            null
        } else {
            {
                openKey = null
                picked = null
            }
        },
        listModifier = Modifier.testTag("weather-sheet"),
    ) {
        if (rows.isEmpty()) {
            item(key = "empty") {
                AppText(stringResource(R.string.weather_empty), AppType.body, Modifier.padding(start = 4.dp), color = Tokens.dimText)
            }
        }
        rows.forEach { row ->
            item(key = row.key) {
                val open = openKey == row.key
                ForecastRowItem(
                    row, open,
                    onClick = {
                        openKey = if (open) null else row.key
                        picked = null
                    },
                ) {
                    GraphArea(row, series, units, now, zone, picked) { picked = it }
                }
            }
        }
    }
}

@Composable
private fun ForecastRowItem(row: ForecastRow, open: Boolean, onClick: () -> Unit, graph: @Composable () -> Unit) {
    val density = LocalDensity.current
    val action = stringResource(if (open) R.string.weather_row_action_collapse else R.string.weather_row_action_expand)
    val state = stringResource(if (open) R.string.weather_row_expanded else R.string.weather_row_collapsed)
    val title = stringResource(
        R.string.weather_row_title,
        labelText(row.label),
        stringResource(if (row.isDaytime) R.string.weather_high else R.string.weather_low),
        row.temp,
    )
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().testTag("weather-row-${row.key}")
                .clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
                .semantics { stateDescription = state },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(GLYPH_DP * density.fontScale).weatherGlyph(row.glyph, Tokens.text, GLYPH_STROKE * density.fontScale))
            Column(Modifier.weight(1f)) {
                AppText(title, AppType.body)
                AppText(row.text ?: stringResource(conditionName(row.condition)), AppType.body, color = Tokens.dimText)
            }
        }
        AnimatedVisibility(open) { graph() }
    }
}

@Composable
private fun GraphArea(row: ForecastRow, series: SeriesLoad, units: Units, now: Instant, zone: ZoneId, picked: Float?, onPick: (Float) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("weather-graph-area"), contentAlignment = Alignment.CenterStart) {
        when (series) {
            SeriesLoad.Loading -> Unit
            SeriesLoad.Absent -> NoGraph()
            is SeriesLoad.Loaded -> {
                val graph = remember(series, row, now, units) { periodGraph(series.series, row.period, now, units) }
                if (graph == null) NoGraph() else PeriodGraphView(graph, zone, selection = picked, onSelect = onPick)
            }
        }
    }
}

@Composable
private fun NoGraph() = AppText(stringResource(R.string.weather_no_graph), AppType.body, color = Tokens.dimText)

@Composable
private fun labelText(label: PeriodLabel): String {
    val locale = LocalLocale.current.platformLocale
    return when (label) {
        PeriodLabel.Today -> stringResource(R.string.weather_label_today)
        PeriodLabel.Tonight -> stringResource(R.string.weather_label_tonight)
        PeriodLabel.Overnight -> stringResource(R.string.weather_label_overnight)
        is PeriodLabel.Weekday -> {
            val day = label.day.getDisplayName(TextStyle.FULL, locale)
            if (label.night) stringResource(R.string.weather_label_night, day) else day
        }
    }
}

@StringRes
private fun conditionName(condition: Condition): Int = when (condition) {
    Condition.CLEAR_DAY -> R.string.weather_condition_clear_day
    Condition.CLEAR_NIGHT -> R.string.weather_condition_clear_night
    Condition.PARTLY_CLOUDY_DAY -> R.string.weather_condition_partly_cloudy_day
    Condition.PARTLY_CLOUDY_NIGHT -> R.string.weather_condition_partly_cloudy_night
    Condition.CLOUDY -> R.string.weather_condition_cloudy
    Condition.FOG -> R.string.weather_condition_fog
    Condition.HAZE -> R.string.weather_condition_haze
    Condition.SMOKE -> R.string.weather_condition_smoke
    Condition.DUST -> R.string.weather_condition_dust
    Condition.DRIZZLE -> R.string.weather_condition_drizzle
    Condition.RAIN -> R.string.weather_condition_rain
    Condition.SHOWERS -> R.string.weather_condition_showers
    Condition.THUNDERSTORM -> R.string.weather_condition_thunderstorm
    Condition.HAIL -> R.string.weather_condition_hail
    Condition.FREEZING_RAIN -> R.string.weather_condition_freezing_rain
    Condition.SLEET -> R.string.weather_condition_sleet
    Condition.SNOW -> R.string.weather_condition_snow
    Condition.BLOWING_SNOW -> R.string.weather_condition_blowing_snow
    Condition.BLIZZARD -> R.string.weather_condition_blizzard
    Condition.WIND -> R.string.weather_condition_wind
    Condition.HOT -> R.string.weather_condition_hot
    Condition.COLD -> R.string.weather_condition_cold
    Condition.TORNADO -> R.string.weather_condition_tornado
}
