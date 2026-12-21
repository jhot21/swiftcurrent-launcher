package me.jhot.swiftcurrent.ui.weather

import me.jhot.swiftcurrent.weather.PeriodGraph
import java.time.Duration
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Keeps a selected position inside the part of the window that has samples: nothing is drawn before the first
 * hour's centre or after the last one's. The shared selection is always stored clamped, so the time, values and
 * dots can never disagree at the edges.
 */
internal fun clampScrub(fraction: Float, slots: List<GraphSlot>): Float {
    if (slots.isEmpty()) return fraction
    return fraction.coerceIn(slots.first().center, slots.last().center)
}

/**
 * The value of [values] at [fraction] of the window, linear between the two hourly samples either side, which is
 * exactly what the drawn line does. Null when either neighbour is missing: gaps are never bridged, and a lone hour
 * only has a value on its own centre.
 */
internal fun interpolateAt(values: List<Double?>, slots: List<GraphSlot>, fraction: Float): Double? {
    if (slots.isEmpty() || values.isEmpty()) return null
    val at = clampScrub(fraction, slots)
    val i = slots.indexOfLast { it.center <= at }.coerceAtLeast(0)
    if (i >= values.size) return null
    val here = values[i] ?: return null
    val next = slots.getOrNull(i + 1)
    val t = if (next == null) 0f else (at - slots[i].center) / (next.center - slots[i].center)
    if (t <= 1e-6f) return here
    val after = values.getOrNull(i + 1) ?: return null
    return here + (after - here) * t
}

/** The slot [fraction] falls in, which is the bar under the cursor; the slots tile the window, so the ends clamp. */
internal fun slotAt(slots: List<GraphSlot>, fraction: Float): Int {
    val index = slots.indexOfLast { fraction >= it.center - it.width / 2 }
    return index.coerceAtLeast(0)
}

enum class ScrubDecision { Undecided, Claim, Yield }

/** How far a finger must travel, in dp, before the graph decides between scrubbing and letting the sheet scroll. */
internal const val SCRUB_SLOP_DP = 10f

/** Scrubbing needs sideways travel at least this many times the vertical travel; scrolling is the commoner gesture. */
internal const val SCRUB_HORIZONTAL_RATIO = 2f

/**
 * Decides from the finger's travel since it touched down ([dx], [dy] and [slop] in the same unit). Until it has
 * moved [slop] nothing is decided; after that only a clearly horizontal movement takes the gesture.
 */
internal fun scrubDecision(dx: Float, dy: Float, slop: Float): ScrubDecision = when {
    hypot(dx, dy) < slop -> ScrubDecision.Undecided
    abs(dx) > SCRUB_HORIZONTAL_RATIO * abs(dy) -> ScrubDecision.Claim
    else -> ScrubDecision.Yield
}

/** The wall-clock time at [fraction] of the graph's window, in whatever zone and clock style [format] carries. */
internal fun scrubTime(graph: PeriodGraph, fraction: Float, format: DateTimeFormatter): String {
    val span = Duration.between(graph.from, graph.to).toMillis()
    return format.format(graph.from.plusMillis((span * fraction.toDouble()).toLong()))
}

/**
 * The panel's values at [fraction]: each line interpolated, or for the rain bars the bar under the cursor. A
 * missing value reads as [gap]. Whole numbers, as the axis labels are.
 */
internal fun readoutValues(panel: GraphPanel, fraction: Float, gap: String): String {
    val values: List<Double?> = if (panel.kind == PanelKind.PRECIPITATION) {
        listOf(panel.bars.getOrNull(slotAt(panel.slots, fraction))?.toDouble())
    } else {
        panel.lines.map { interpolateAt(it.values, panel.slots, fraction) }
    }
    return if (panel.kind == PanelKind.WIND) {
        values.joinToString(" / ") { it?.roundToInt()?.toString() ?: gap } + " " + panel.unit
    } else {
        values.joinToString(" / ") { it?.let { v -> "${v.roundToInt()}${panel.unit}" } ?: gap }
    }
}

/** The line shown beside a panel's caption: the time, then the values. [pattern] takes the time as %1$s and the values as %2$s. */
internal fun readoutText(panel: GraphPanel, fraction: Float, time: String, gap: String, pattern: String): String =
    pattern.format(time, readoutValues(panel, fraction, gap))
