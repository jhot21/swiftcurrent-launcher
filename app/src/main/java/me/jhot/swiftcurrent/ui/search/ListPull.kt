package me.jhot.swiftcurrent.ui.search

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import me.jhot.swiftcurrent.ui.design.SheetDrag

/**
 * Turns what the results list could not scroll into movement of the page, so a list that is
 * mid-scroll never moves or closes it.
 *
 * It acts only while a finger is down: a screen reader's scroll, Page Up/Down and the mouse wheel
 * arrive as the same kind of scroll but never end in a release, and would leave the page stranded.
 */
class ListPull(private val drag: SheetDrag) : NestedScrollConnection {
    private var fingerDown = false
    private var listScrolled = false
    private var cancelled = false

    fun onFingerDown() {
        fingerDown = true
        listScrolled = false
        cancelled = false
    }

    /** [cancelled]: the gesture was taken away. Compose then reports a fling of zero, which must not close. */
    fun onFingerUp(cancelled: Boolean) {
        fingerDown = false
        if (!cancelled) return
        this.cancelled = true
        drag.cancel()
    }

    // Dragging back up returns the page before the list scrolls.
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (drag.closing) return available
        if (!fromFinger(source) || available.y >= 0f || drag.offset <= 0f) return Offset.Zero
        drag.grab()
        return Offset(0f, drag.dragBy(available.y))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (!fromFinger(source)) return Offset.Zero
        if (consumed.y != 0f) listScrolled = true
        if (available.y <= 0f) return Offset.Zero
        drag.grab()
        return Offset(0f, drag.dragBy(available.y))
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (drag.closing) return available
        if (drag.offset <= 0f) return Velocity.Zero
        // A quick scroll back to the top must not turn into a close, so only the distance counts then.
        if (!cancelled) drag.release(available.y, flickAllowed = !listScrolled)
        listScrolled = false
        return available
    }

    private fun fromFinger(source: NestedScrollSource) = fingerDown && source == NestedScrollSource.UserInput
}

/** 1 at rest, half at [closePx] where letting go closes, then on to nothing as the page clears [height]. */
internal fun pageAlpha(offset: Float, closePx: Float, height: Float): Float = when {
    offset <= 0f -> 1f
    offset <= closePx || height <= closePx -> (1f - 0.5f * offset / closePx).coerceIn(0f, 1f)
    else -> (0.5f * (1f - (offset - closePx) / (height - closePx))).coerceIn(0f, 1f)
}
