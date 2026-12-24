package me.jhot.swiftcurrent.ui.weather

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

enum class LineStyle { SOLID, DOTTED }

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
    val slots: List<GraphSlot>,
    /** What follows a value in the readout: `°` and `%` after each, `mph` or `km/h` once after the last. */
    val unit: String,
    /** Where the period ends, as a share of the window's width; null when the window ends with it. */
    val periodEndAt: Float? = null,
)

/**
 * Where one hourly sample sits on the shared time axis, as shares of the window's width: [center] is the middle of
 * its hour clipped to the window, [width] that clipped hour's share. A window that starts or ends off the hour
 * (the period in progress) has a short first or last slot, and the slots still end exactly at 1.
 */
class GraphSlot(val center: Float, val width: Float)

internal fun graphSlots(graph: PeriodGraph, count: Int): List<GraphSlot> {
    val span = Duration.between(graph.from, graph.to).toMillis().toDouble()
    if (span <= 0.0) return emptyList()
    return List(count) { n ->
        val start = n * MILLIS_PER_HOUR
        val end = minOf(start + MILLIS_PER_HOUR, span.toLong())
        GraphSlot(((start + end) / 2.0 / span).toFloat(), ((end - start) / span).toFloat())
    }
}

private const val MILLIS_PER_HOUR = 3_600_000L

/** The wall-clock pattern for the phone's 12/24-hour choice: ticks show the hour, "Last updated" the minutes too. */
internal fun timePattern(locale: Locale, use24h: Boolean, minutes: Boolean): String {
    val skeleton = when {
        use24h -> "Hm"
        minutes -> "hma"
        else -> "ha"
    }
    return DateFormat.getBestDateTimePattern(locale, skeleton)
}

/** The pure layout of [graph]: panels with nothing to draw are left out, gusts only appear when NWS gave some. */
internal fun graphPanels(graph: PeriodGraph, zone: ZoneId, locale: Locale, use24h: Boolean): List<GraphPanel> {
    val ticks = graphTicks(graph.from, graph.to, zone).let { instants ->
        val span = Duration.between(graph.from, graph.to).toMillis().toFloat()
        val format = DateTimeFormatter.ofPattern(timePattern(locale, use24h, minutes = false), locale).withZone(zone)
        instants.map { GraphTick(Duration.between(graph.from, it).toMillis() / span, format.format(it)) }
    }

    val periodEndAt = graph.periodEnd?.let {
        Duration.between(graph.from, it).toMillis() / Duration.between(graph.from, graph.to).toMillis().toFloat()
    }

    fun List<Double?>.has() = any { it != null }
    val slots = graphSlots(graph, listOf(graph.temperature, graph.feelsLike, graph.wind, graph.gust, graph.precip, graph.sky, graph.humidity).maxOf { it.size })
    val panels = mutableListOf<GraphPanel>()

    if (graph.temperature.has() || graph.feelsLike.has()) {
        val lines = buildList {
            if (graph.temperature.has()) add(GraphLine(LineStyle.SOLID, dim = false, graph.temperature))
            if (graph.feelsLike.has()) add(GraphLine(LineStyle.DOTTED, dim = true, graph.feelsLike))
        }
        val all = lines.flatMap { it.values }.filterNotNull()
        val low = all.min()
        val high = all.max()
        panels += GraphPanel(
            PanelKind.TEMPERATURE, lines, emptyList(), low, high,
            "${low.roundToInt()}°", "${high.roundToInt()}°", ticks,
            if (graph.feelsLike.has() && graph.temperature.has()) R.string.weather_graph_caption_temperature_feels else R.string.weather_graph_caption_temperature,
            slots, "°",
        )
    }

    if (graph.wind.has() || graph.gust.has()) {
        val lines = buildList {
            if (graph.wind.has()) add(GraphLine(LineStyle.SOLID, dim = false, graph.wind))
            if (graph.gust.has()) add(GraphLine(LineStyle.DOTTED, dim = true, graph.gust))
        }
        // A floor under the scale, so an all-calm stretch sits on the baseline instead of at mid-height.
        val floor = if (graph.windUnit == WindUnit.MPH) 10.0 else 16.0
        val high = maxOf(lines.flatMap { it.values }.filterNotNull().max(), floor)
        val unit = when (graph.windUnit) {
            WindUnit.MPH -> "mph"
            WindUnit.KMH -> "km/h"
        }
        panels += GraphPanel(
            PanelKind.WIND, lines, emptyList(), 0.0, high, "0 $unit", "${high.roundToInt()} $unit", ticks,
            if (graph.gust.has()) R.string.weather_graph_caption_wind_gusts else R.string.weather_graph_caption_wind,
            slots, unit,
        )
    }

    // Bars and two lines on one 0-100 scale read as crowded, so the chance of rain has a panel of its own.
    if (graph.precip.any { it != null }) {
        panels += GraphPanel(PanelKind.PRECIPITATION, emptyList(), graph.precip, 0.0, 100.0, "0%", "100%", ticks, R.string.weather_graph_caption_precip, slots, "%")
    }
    val sky = graph.sky.map { it?.toDouble() }
    val humidity = graph.humidity.map { it?.toDouble() }
    if (sky.has() || humidity.has()) {
        val lines = buildList {
            if (sky.has()) add(GraphLine(LineStyle.SOLID, dim = false, sky))
            if (humidity.has()) add(GraphLine(LineStyle.DOTTED, dim = true, humidity))
        }
        val caption = when {
            sky.has() && humidity.has() -> R.string.weather_graph_caption_sky_humidity
            sky.has() -> R.string.weather_graph_caption_sky
            else -> R.string.weather_graph_caption_humidity
        }
        panels += GraphPanel(PanelKind.SKY, lines, emptyList(), 0.0, 100.0, "0%", "100%", ticks, caption, slots, "%")
    }
    return panels.map { it.endingAt(periodEndAt) }
}

private fun GraphPanel.endingAt(at: Float?) =
    GraphPanel(kind, lines, bars, rangeMin, rangeMax, minLabel, maxLabel, ticks, caption, slots, unit, at)

private val PanelHeight = 56.dp
private val LabelWidth = 48.dp

/** From this font scale the readout goes under its caption instead of beside it. */
private const val READOUT_OWN_LINE_FONT_SCALE = 1.3f

/**
 * One period's graph: a stack of panels on a shared time axis. The canvases are decorative; the root speaks for them.
 * [selection] is the picked point as a share of the window's width, or null; the caller keeps it so it outlives this
 * view being scrolled off screen, and clears it when the row closes.
 */
@Composable
fun PeriodGraphView(
    graph: PeriodGraph,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    selection: Float? = null,
    onSelect: (Float) -> Unit = {},
) {
    val locale = LocalLocale.current.platformLocale
    val use24h = DateFormat.is24HourFormat(LocalContext.current)
    val panels = remember(graph, zone, locale, use24h) { graphPanels(graph, zone, locale, use24h) }
    if (panels.isEmpty()) return
    val resources = LocalContext.current.resources
    val spoken = remember(graph, panels, resources) { spokenDescription(resources, graph, panels) }
    val fontScale = LocalDensity.current.fontScale
    val timeFormat = remember(locale, zone, use24h) {
        DateTimeFormatter.ofPattern(timePattern(locale, use24h, minutes = true), locale).withZone(zone)
    }
    val gap = stringResource(R.string.weather_graph_gap)
    val pattern = stringResource(R.string.weather_graph_readout)
    // Clamped here as well as when it is picked, so a window that changed under it cannot leave it off the data.
    val at = selection?.let { clampScrub(it, panels.first().slots) }
    val time = at?.let { scrubTime(graph, it, timeFormat) }
    Column(modifier.testTag("period-graph").clearAndSetSemantics { contentDescription = spoken }) {
        panels.forEach { panel ->
            val caption = stringResource(panel.caption)
            val captionIndent = Modifier.fillMaxWidth().padding(start = LabelWidth * fontScale)
            if (at == null || time == null) {
                AppText(caption, AppType.label, captionIndent, color = Tokens.dimText)
            } else {
                val readout = readoutText(panel, at, time, gap, pattern)
                val readoutTag = Modifier.testTag("graph-readout-${tagFor(panel.kind)}")
                if (fontScale >= READOUT_OWN_LINE_FONT_SCALE) {
                    // Too big for both on one line: the caption keeps its words and the readout sits under it.
                    Column(captionIndent) {
                        AppText(caption, AppType.label, color = Tokens.dimText)
                        AppText(readout, AppType.label, readoutTag, maxLines = 1)
                    }
                } else {
                    Row(captionIndent, verticalAlignment = Alignment.Bottom) {
                        // The readout is never the part that gives way: the caption ellipsizes first.
                        AppText(caption, AppType.label, Modifier.weight(1f, fill = false), color = Tokens.dimText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(12.dp))
                        AppText(readout, AppType.label, readoutTag, maxLines = 1)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(
                    Modifier.width(LabelWidth * fontScale).height(PanelHeight * fontScale),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    AppText(panel.maxLabel, AppType.caption, color = Tokens.dimText, maxLines = 1)
                    AppText(panel.minLabel, AppType.caption, color = Tokens.dimText, maxLines = 1)
                }
                PanelCanvas(
                    panel, at,
                    Modifier.weight(1f).height(PanelHeight * fontScale)
                        .scrubGesture { onSelect(clampScrub(it, panel.slots)) }
                        .testTag(tagFor(panel.kind)),
                )
            }
        }
        val ticks = panels.first().ticks
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(LabelWidth * fontScale))
            BoxWithTicks(ticks, Modifier.weight(1f).height(20.dp * fontScale))
        }
    }
}

/**
 * Picks a point by touch without taking scrolls from the sheet. Nothing is claimed on touch-down: until the finger
 * has travelled [SCRUB_SLOP_DP] the gesture is undecided, then a clearly horizontal movement scrubs and anything
 * else is left to the list. A lift that never moved far is a tap and picks that spot, unless the list took the
 * gesture first.
 */
private fun Modifier.scrubGesture(onScrub: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = SCRUB_SLOP_DP.dp.toPx()
        var claimed = false
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (change.changedToUp()) {
                if (!claimed && !change.isConsumed) onScrub(change.position.x / size.width)
                return@awaitEachGesture
            }
            if (!claimed) {
                if (change.isConsumed) return@awaitEachGesture
                val travel = change.position - down.position
                when (scrubDecision(travel.x, travel.y, slop)) {
                    ScrubDecision.Yield -> return@awaitEachGesture
                    ScrubDecision.Claim -> claimed = true
                    ScrubDecision.Undecided -> {
                        // The list takes a scroll in this same pass, after this handler has run, so only the final
                        // pass shows it. Without this check a short vertical drag would lift as a tap and pick.
                        val after = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                        if (after == null || after.isConsumed) return@awaitEachGesture
                        continue
                    }
                }
            }
            change.consume()
            onScrub(change.position.x / size.width)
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
private fun PanelCanvas(panel: GraphPanel, selection: Float?, modifier: Modifier) {
    Canvas(modifier) {
        val strokeWidth = 2.dp.toPx()
        // Faint baseline and tick marks, so the time axis reads without gridlines competing with the data. Clipped to
        // the canvas so the baseline keeps its half-thickness look; the picked dots, drawn later, may overflow.
        clipRect {
            drawLine(Tokens.dimText, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            panel.ticks.forEach { tick ->
                val x = tick.fraction * size.width
                drawLine(Tokens.dimText, Offset(x, size.height - 4.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            }
        }
        panel.periodEndAt?.let {
            val x = it * size.width
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            drawLine(Tokens.dimText, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        }
        fun y(value: Double): Float {
            val range = panel.rangeMax - panel.rangeMin
            val unit = if (range <= 0.0) 0.5 else (value - panel.rangeMin) / range
            val inset = strokeWidth
            return (size.height - inset - (size.height - 2 * inset) * unit.toFloat())
        }
        // The picked bar is drawn in the bright line colour, so it stands out from the dim ones.
        val picked = selection?.let { slotAt(panel.slots, it) }
        panel.bars.forEachIndexed { index, value ->
            if (value == null || value <= 0) return@forEachIndexed
            val top = y(value.toDouble())
            val slot = panel.slots[index]
            val width = slot.width * size.width * 0.6f
            drawRect(if (index == picked) Tokens.text else Tokens.dimText, Offset(slot.center * size.width - width / 2, top), Size(width, size.height - top))
        }
        panel.lines.forEach { line -> drawSeries(line, panel.slots, strokeWidth, ::y) }
        if (selection != null) {
            panel.lines.forEach { line ->
                val value = interpolateAt(line.values, panel.slots, selection) ?: return@forEach
                drawPoint(Offset(selection * size.width, y(value)), if (line.dim) Tokens.dimText else Tokens.text, strokeWidth)
            }
        }
    }
}

/** A dot on a line, ringed in the sheet's colour so it reads where lines cross or run close. */
private fun DrawScope.drawPoint(center: Offset, color: Color, strokeWidth: Float) {
    drawCircle(Tokens.sheet, strokeWidth * 3f, center)
    drawCircle(color, strokeWidth * 2.25f, center)
}

private fun DrawScope.drawSeries(line: GraphLine, slots: List<GraphSlot>, strokeWidth: Float, y: (Double) -> Float) {
    val effect = when (line.style) {
        LineStyle.SOLID -> null
        LineStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(0.1f, 4.dp.toPx()))
    }
    val stroke = Stroke(strokeWidth, cap = if (line.style == LineStyle.DOTTED) StrokeCap.Round else StrokeCap.Butt, pathEffect = effect)
    val color = if (line.dim) Tokens.dimText else Tokens.text
    graphRuns(line.values).forEach { run ->
        if (run.size == 1) {
            // A one-hour value has no segment to stroke, so it is a dot.
            drawCircle(color, strokeWidth * 0.75f, Offset(slots[run[0].index].center * size.width, y(run[0].value)))
        } else {
            val path = Path()
            run.forEachIndexed { n, point ->
                val x = slots[point.index].center * size.width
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

private fun spokenDescription(resources: Resources, graph: PeriodGraph, panels: List<GraphPanel>): String {
    val parts = buildList {
        panels.forEach { panel ->
            when (panel.kind) {
                PanelKind.TEMPERATURE -> {
                    // The headline range is the temperature's own; feels-like only stands in when there is none.
                    val values = graph.temperature.filterNotNull().ifEmpty { graph.feelsLike.filterNotNull() }
                    add(resources.getString(R.string.weather_graph_spoken_temperature, values.min().roundToInt(), values.max().roundToInt()))
                }
                PanelKind.WIND -> {
                    // The real maximum, not the scale's floor.
                    val top = (graph.wind + graph.gust).filterNotNull().max().roundToInt()
                    add(resources.getString(if (graph.windUnit == WindUnit.MPH) R.string.weather_graph_spoken_wind_mph else R.string.weather_graph_spoken_wind_kmh, top))
                }
                PanelKind.SKY -> Unit
                PanelKind.PRECIPITATION -> panel.bars.filterNotNull().maxOrNull()?.takeIf { it > 0 }?.let { add(resources.getString(R.string.weather_graph_spoken_precip, it)) }
            }
        }
    }
    return parts.joinToString(", ")
}
