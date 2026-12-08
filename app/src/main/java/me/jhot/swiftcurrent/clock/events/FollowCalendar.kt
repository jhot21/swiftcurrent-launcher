package me.jhot.swiftcurrent.clock.events

import me.jhot.swiftcurrent.agenda.AgendaEvent
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Rule
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What a calendar check makes of one event alarm. */
sealed interface FollowResult {
    /** [alarm] is the alarm as it should now be; equal to the stored one when nothing changed. */
    data class Keep(val alarm: Alarm) : FollowResult

    /** The event is gone: the alarm goes too. */
    data class Removed(val alarm: Alarm) : FollowResult
}

/** The event alarm's link to its calendar occurrence, or null for any other kind. */
val Rule.eventLink: EventLink?
    get() = when (this) {
        is Rule.EventOffset -> event
        is Rule.EventFixed -> event
        else -> null
    }

/** Keeps event alarms in step with their calendar occurrence: an offset alarm follows a move, any is removed with its event. */
object FollowCalendar {
    fun link(event: AgendaEvent) = EventLink(event.key, event.calendarId, event.title, event.start)

    /**
     * Whether [at] can still be set. The current minute is already ringing, so saving it would either miss the ring or
     * fire at once; only a later minute is a real choice.
     */
    fun canSave(at: Instant, now: Instant): Boolean =
        at.truncatedTo(ChronoUnit.MINUTES).isAfter(now.truncatedTo(ChronoUnit.MINUTES))

    /** When an event rule rings, whatever the time now. */
    fun ringsAt(rule: Rule.EventOffset): Instant =
        rule.event.start.minus(Duration.ofMinutes(rule.minutes.toLong())).truncatedTo(ChronoUnit.MINUTES)

    /**
     * The occurrence [link] belongs to, or null when it is gone. A moved one-off keeps its key; a moved series
     * occurrence is found again on the same local date; a re-synced id is found by calendar, title and start;
     * a split series by calendar, title and date.
     */
    fun match(link: EventLink, events: List<AgendaEvent>, zone: ZoneId): AgendaEvent? {
        events.firstOrNull { it.key == link.key }?.let { return it }

        val storedDate = link.start.atZone(zone).toLocalDate()
        val sameSeriesAndDate = events.filter {
            it.key.seriesId == link.key.seriesId && it.start.atZone(zone).toLocalDate() == storedDate
        }
        sameSeriesAndDate.minByOrNull { Duration.between(link.start, it.start).abs() }?.let { return it }

        events.firstOrNull {
            it.calendarId == link.calendarId && it.title == link.title && it.start == link.start
        }?.let { return it }

        // "This and following" ends the series and starts another under a new id, possibly at a new time.
        if (link.key.instanceMs == null) return null
        return events
            .filter {
                it.key.instanceMs != null && it.calendarId == link.calendarId && it.title == link.title &&
                    it.start.atZone(zone).toLocalDate() == storedDate
            }
            .minByOrNull { Duration.between(link.start, it.start).abs() }
    }

    /**
     * The alarm after its occurrence was looked for: [event] is what [match] found, null when nothing did. An offset
     * alarm follows a move, or is dropped when the new time has passed; a picked time stays; declines are ignored, as
     * the read keeps declined events. A label that was the event's title (or [untitled]) follows a rename.
     */
    fun apply(alarm: Alarm, event: AgendaEvent?, now: Instant, untitled: String): FollowResult {
        val old = alarm.rule.eventLink ?: return FollowResult.Keep(alarm)
        if (event == null) return FollowResult.Removed(alarm)
        val link = link(event)
        // An untitled event's alarm was labelled [untitled], so it takes the title the event gets later.
        val label = if (event.title != null && alarm.label == (old.title ?: untitled)) event.title else alarm.label
        val followed = when (val rule = alarm.rule) {
            is Rule.EventOffset -> {
                val next = rule.copy(event = link)
                val moved = event.start != old.start
                alarm.copy(rule = next, dropped = alarm.dropped || (moved && !canSave(ringsAt(next), now)))
            }
            is Rule.EventFixed -> alarm.copy(rule = rule.copy(event = link))
            else -> alarm
        }
        return FollowResult.Keep(followed.copy(label = label))
    }
}
