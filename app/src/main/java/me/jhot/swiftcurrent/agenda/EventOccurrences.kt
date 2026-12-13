package me.jhot.swiftcurrent.agenda

import java.time.Instant

/**
 * One occurrence of an event as search sees it. [seriesId] is the id a repeating series answers to: an occurrence
 * that was edited on its own has its own event id, but its original's id is the series.
 */
data class EventOccurrence(
    val event: AgendaEvent,
    val calendarName: String,
    val seriesId: Long,
    val recurring: Boolean,
    val declined: Boolean,
    val cancelled: Boolean,
)

/**
 * Every occurrence of every calendar for a year from [readAt]. [granted] false means the permission was missing,
 * so nothing was read.
 */
data class EventSnapshot(val readAt: Instant, val occurrences: List<EventOccurrence>, val granted: Boolean)

object EventOccurrences {
    /**
     * What search offers: occurrences that are not declined, cancelled or over, one per series (its ongoing
     * occurrence, else its next), soonest first. Declined ones go before the choice, so a declined instance
     * lets the next accepted one stand for its series. A moved instance has no repeat rule of its own, so the
     * repeat mark comes from its series, read before the filter so that declined instances still count.
     */
    fun select(rows: List<EventOccurrence>, now: Instant): List<EventOccurrence> {
        val repeating = rows.filter { it.recurring }.map { it.seriesId }.toSet()
        return rows.asSequence()
            .filter { !it.declined && !it.cancelled && it.event.end.isAfter(now) }
            .groupBy { it.seriesId }
            .values
            .map { series -> series.minBy { it.event.start } }
            .map { it.copy(recurring = it.seriesId in repeating) }
            .sortedBy { it.event.start }
    }
}
