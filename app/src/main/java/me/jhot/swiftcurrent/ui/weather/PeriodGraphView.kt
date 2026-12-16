package me.jhot.swiftcurrent.ui.weather

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.ui.design.AppText
import me.jhot.swiftcurrent.ui.design.AppType
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.weather.PeriodGraph
import me.jhot.swiftcurrent.weather.WindUnit
import me.jhot.swiftcurrent.weather.graphTicks
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class PanelKind { TEMPERATURE, WIND, PRECIPITATION, SKY }

enum class LineStyle { SOLID, DASHED, DOTTED }

/** One drawn series. [dim] picks `Tokens.dimText` over `Tokens.text`; values are in the panel's display unit. */
class GraphLine(val style: LineStyle, val dim: Boolean, val values: List<Double?>)

/** A tick on the shared time axis: [fraction] of the window's width, and its wall-clock label. */
class GraphTick(val fraction: Float, val label: String)

/**
 * One panel of the graph, ready to draw. Everything is in the range [rangeMin]..[rangeMax], the scale the
 * lines and [bars] are drawn on; the labels name its ends.
 */
class GraphPanel(
    val kind: PanelKind,
    val lines: List<GraphLine>,
    val bars: List<Int?>,
    val rangeMin: Double,
    val rangeMax: Double,
    val minLabel: String,
    val maxLabel: String,
    val ticks: List<GraphTick>,
    @StringRes val caption: Int,
)

/** The pure layout of [graph]: panels with nothing to draw are left out, gusts only appear when NWS gave some. */
internal fun graphPanels(graph: PeriodGraph, zone: ZoneId, locale: Locale): List<GraphPanel> {
    val ticks = graphTicks(graph.from, graph.to, zone).let { instants ->
        val span = Duration.between(graph.from, graph.to).toMillis().toFloat()
        val format = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "j"), locale).withZone(zone)
        instants.map { GraphTick(Duration.between(graph.from, it).toMillis() / span, format.format(it)) }
    }

    fun List<Double?>.has() = any { it != null }
    val panels = mutableListOf<GraphPanel>()

    if (graph.temperature.has() || graph.feelsLike.has()) {
        val lines = buildList {
            if (graph.temperature.has()) add(GraphLine(LineStyle.SOLID, dim = false, graph.temperature))
            if (graph.feelsLike.has()) add(GraphLine(LineStyle.DASHED, dim = true, graph.feelsLike))
        }
        val all = lines.flatMap { it.values }.filterNotNull()
        val low = all.min()
        val high = all.max()
        panels += GraphPanel(
            PanelKind.TEMPERATURE, lines, emptyList(), low, high,
            "${low.roundToInt()}°", "${high.roundToInt()}°", ticks,
            if (graph.feelsLike.has() && graph.temperature.has()) R.string.weather_graph_caption_temperature_feels else R.string.weather_graph_caption_temperature,
        )
    }

    if (graph.wind.has() || graph.gust.has()) {
        val lines = buildList {
            if (graph.wind.has()) add(GraphLine(LineStyle.SOLID, dim = false, graph.wind))
            if (graph.gust.has()) add(GraphLine(LineStyle.DOTTED, dim = false, graph.gust))
        }
        val high = lines.flatMap { it.values }.filterNotNull().max()
        val unit = when (graph.windUnit) {
            WindUnit.MPH -> "mph"
            WindUnit.KMH -> "km/h"
        }
        panels += GraphPanel(
            PanelKind.WIND, lines, emptyList(), 0.0, high, "0 $unit", "${high.roundToInt()} $unit", ticks,
            if (graph.gust.has()) R.string.weather_graph_caption_wind_gusts else R.string.weather_graph_caption_wind,
        )
    }

    // Bars and two lines on one 0-100 scale read as crowded, so the chance of rain has a panel of its own.
    if (graph.precip.any { it != null }) {
        panels += GraphPanel(PanelKind.PRECIPITATION, emptyList(), graph.precip, 0.0, 100.0, "0%", "100%", ticks, R.string.weather_graph_caption_precip)
    }
    val sky = graph.sky.map { it?.toDouble() }
    val humidity = graph.humidity.map { it?.toDouble() }
    if (sky.has() || humidity.has()) {
        val lines = buildList {
            if (sky.has()) add(GraphLine(LineStyle.SOLID, dim = false, sky))
            if (humidity.has()) add(GraphLine(LineStyle.DASHED, dim = true, humidity))
        }
        val caption = when {
            sky.has() && humidity.has() -> R.string.weather_graph_caption_sky_humidity
            sky.has() -> R.string.weather_graph_caption_sky
            else -> R.string.weather_graph_caption_humidity
        }
        panels += GraphPanel(PanelKind.SKY, lines, emptyList(), 0.0, 100.0, "0%", "100%", ticks, caption)
    }
    return panels
}

private val PanelHeight = 56.dp
private val LabelWidth = 48.dp

/** One period's graph: a stack of panels on a shared time axis. The canvases are decorative; the root speaks for them. */
@Composable
fun PeriodGraphView(graph: PeriodGraph, zone: ZoneId, modifier: Modifier = Modifier) {
    val locale = LocalLocale.current.platformLocale
    val panels = remember(graph, zone, locale) { graphPanels(graph, zone, locale) }
    if (panels.isEmpty()) return
    val spoken = spokenDescription(graph, panels)
    val fontScale = LocalDensity.current.fontScale
    Column(modifier.testTag("period-graph").clearAndSetSemantics { contentDescription = spoken }) {
        panels.forEach { panel ->
            AppText(stringResource(panel.caption), AppType.label, color = Tokens.dimText, modifier = Modifier.padding(start = LabelWidth * fontScale))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(
                    Modifier.width(LabelWidth * fontScale).height(PanelHeight * fontScale),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    AppText(panel.maxLabel, AppType.caption, color = Tokens.dimText, maxLines = 1)
                    AppText(panel.minLabel, AppType.caption, color = Tokens.dimText, maxLines = 1)
                }
                PanelCanvas(panel, graph, Modifier.weight(1f).height(PanelHeight * fontScale).testTag(tagFor(panel.kind)))
            }
        }
        val ticks = panels.first().ticks
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(LabelWidth * fontScale))
            BoxWithTicks(ticks, Modifier.weight(1f).height(20.dp * fontScale))
        }
    }
}

private fun tagFor(kind: PanelKind) = when (kind) {
    PanelKind.TEMPERATURE -> "graph-temperature"
    PanelKind.WIND -> "graph-wind"
    PanelKind.PRECIPITATION -> "graph-precipitation"
    PanelKind.SKY -> "graph-sky"
}

@Composable
private fun BoxWithTicks(ticks: List<GraphTick>, modifier: Modifier) {
    Box(modifier) {
        ticks.forEach { tick ->
            // Centred on its tick, but kept inside the panel so the end labels are not clipped.
            Layout(
                content = { AppText(tick.label, AppType.caption, color = Tokens.dimText, maxLines = 1, textAlign = TextAlign.Center) },
                modifier = Modifier,
            ) { measurables, constraints ->
                val placeable = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity))
                val x = (tick.fraction * constraints.maxWidth - placeable.width / 2f).roundToInt()
                    .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                layout(constraints.maxWidth, placeable.height) { placeable.place(x, 0) }
            }
        }
    }
}

@Composable
private fun PanelCanvas(panel: GraphPanel, graph: PeriodGraph, modifier: Modifier) {
    Canvas(modifier) {
        val spanHours = Duration.between(graph.from, graph.to).toMillis() / 3_600_000.0
        val hourWidth = (size.width / spanHours).toFloat()
        val strokeWidth = 2.dp.toPx()
        // Faint baseline and tick marks, so the time axis reads without gridlines competing with the data.
        drawLine(Tokens.dimText, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        panel.ticks.forEach { tick ->
            val x = tick.fraction * size.width
            drawLine(Tokens.dimText, Offset(x, size.height - 4.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
        }
        fun y(value: Double): Float {
            val range = panel.rangeMax - panel.rangeMin
            val unit = if (range <= 0.0) 0.5 else (value - panel.rangeMin) / range
            val inset = strokeWidth
            return (size.height - inset - (size.height - 2 * inset) * unit.toFloat())
        }
        panel.bars.forEachIndexed { index, value ->
            if (value == null || value <= 0) return@forEachIndexed
            val top = y(value.toDouble())
            val width = hourWidth * 0.6f
            drawRect(Tokens.dimText, Offset(index * hourWidth + (hourWidth - width) / 2, top), Size(width, size.height - top))
        }
        panel.lines.forEach { line -> drawSeries(line, hourWidth, strokeWidth, ::y) }
    }
}

private fun DrawScope.drawSeries(line: GraphLine, hourWidth: Float, strokeWidth: Float, y: (Double) -> Float) {
    val effect = when (line.style) {
        LineStyle.SOLID -> null
        LineStyle.DASHED -> PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        LineStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(0.1f, 4.dp.toPx()))
    }
    val stroke = Stroke(strokeWidth, cap = if (line.style == LineStyle.DOTTED) StrokeCap.Round else StrokeCap.Butt, pathEffect = effect)
    val color = if (line.dim) Tokens.dimText else Tokens.text
    graphRuns(line.values).forEach { run ->
        if (run.size == 1) {
            // A one-hour value has no segment to stroke, so it is a dot.
            drawCircle(color, strokeWidth * 0.75f, Offset((run[0].index + 0.5f) * hourWidth, y(run[0].value)))
        } else {
            val path = Path()
            run.forEachIndexed { n, point ->
                val x = (point.index + 0.5f) * hourWidth
                if (n == 0) path.moveTo(x, y(point.value)) else path.lineTo(x, y(point.value))
            }
            drawPath(path, color, style = stroke)
        }
    }
}

class GraphPoint(val index: Int, val value: Double)

/** The unbroken stretches of non-null values, in order: a null ends a run, so gaps are never bridged. */
internal fun graphRuns(values: List<Double?>): List<List<GraphPoint>> {
    val runs = mutableListOf<MutableList<GraphPoint>>()
    var current: MutableList<GraphPoint>? = null
    values.forEachIndexed { index, value ->
        if (value == null) {
            current = null
        } else {
            val run = current ?: mutableListOf<GraphPoint>().also { runs += it; current = it }
            run += GraphPoint(index, value)
        }
    }
    return runs
}

@Composable
private fun spokenDescription(graph: PeriodGraph, panels: List<GraphPanel>): String {
    val parts = buildList {
        panels.forEach { panel ->
            when (panel.kind) {
                PanelKind.TEMPERATURE -> {
                    // The headline range is the temperature's own; feels-like only stands in when there is none.
                    val values = graph.temperature.filterNotNull().ifEmpty { graph.feelsLike.filterNotNull() }
                    add(stringResource(R.string.weather_graph_spoken_temperature, values.min().roundToInt(), values.max().roundToInt()))
                }
                PanelKind.WIND -> add(
                    stringResource(
                        if (graph.windUnit == WindUnit.MPH) R.string.weather_graph_spoken_wind_mph else R.string.weather_graph_spoken_wind_kmh,
                        panel.rangeMax.roundToInt(),
                    ),
                )
                PanelKind.SKY -> Unit
                PanelKind.PRECIPITATION -> panel.bars.filterNotNull().maxOrNull()?.takeIf { it > 0 }?.let { add(stringResource(R.string.weather_graph_spoken_precip, it)) }
            }
        }
    }
    return parts.joinToString(", ")
}
