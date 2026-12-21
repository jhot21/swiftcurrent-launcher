package me.jhot.swiftcurrent.ui.weather

import kotlin.math.abs
import kotlin.math.hypot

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
