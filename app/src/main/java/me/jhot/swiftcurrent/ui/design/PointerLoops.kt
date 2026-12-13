package me.jhot.swiftcurrent.ui.design

import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed

/** The next change of pointer [id], or null once the pointer has vanished from the events. */
internal suspend fun AwaitPointerEventScope.nextChange(
    id: PointerId,
    pass: PointerEventPass = PointerEventPass.Main,
): PointerInputChange? = awaitPointerEvent(pass).changes.firstOrNull { it.id == id }

/**
 * Follows a finger this detector owns, consuming every event. [onMove] gets each change before the lift; the
 * lift itself is returned. Null is a cancel: the pointer vanished, or its change was already consumed, which is
 * how a system cancel arrives (a synthetic release, already consumed; a real lift arrives untouched).
 */
internal suspend fun AwaitPointerEventScope.followToLift(
    id: PointerId,
    pass: PointerEventPass = PointerEventPass.Main,
    onMove: (PointerInputChange) -> Unit,
): PointerInputChange? {
    while (true) {
        val change = nextChange(id, pass) ?: return null
        if (change.isConsumed) return null
        change.consume()
        if (change.changedToUpIgnoreConsumed()) return change
        onMove(change)
    }
}
