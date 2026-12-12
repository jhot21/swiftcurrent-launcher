package me.jhot.swiftcurrent.agenda

import me.jhot.swiftcurrent.core.HiddenEvent

/** Drops the events the owner hid from the agenda. */
object AgendaHiding {
    /** The same list instance when nothing is hidden. */
    fun apply(events: List<AgendaEvent>, hidden: Set<HiddenEvent>): List<AgendaEvent> {
        if (hidden.isEmpty()) return events
        return events.filter { e ->
            series(e) !in hidden && occurrence(e)?.let { it in hidden } != true
        }
    }

    /** One occurrence of a repeating event, by the provider's own start; null for a one-off. */
    fun occurrence(e: AgendaEvent): HiddenEvent? = e.key.instanceMs?.let { HiddenEvent(e.hideId, it) }

    /** The whole series, or a one-off. */
    fun series(e: AgendaEvent): HiddenEvent = HiddenEvent(e.hideId, null)
}
