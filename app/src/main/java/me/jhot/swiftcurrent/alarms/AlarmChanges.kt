package me.jhot.swiftcurrent.alarms

import me.jhot.swiftcurrent.agenda.AgendaEvent
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Matches a stored alarm to its calendar occurrence, and decides which rows replace it after a change. */
object AlarmChanges {
    /**
     * The occurrence [alarm] belongs to, or null when it is gone. A moved one-off keeps its key; a moved series
     * occurrence is found again on the same local date; a re-synced id is found by calendar, title and start;
     * a split series by calendar, title and date.
     */
    fun match(alarm: EventAlarm, events: List<AgendaEvent>, zone: ZoneId): AgendaEvent? {
        events.firstOrNull { it.key == alarm.key }?.let { return it }

        val storedDate = alarm.eventStart.atZone(zone).toLocalDate()
        val sameSeriesAndDate = events.filter {
            it.key.seriesId == alarm.key.seriesId && it.start.atZone(zone).toLocalDate() == storedDate
        }
        sameSeriesAndDate.minByOrNull { Duration.between(alarm.eventStart, it.start).abs() }?.let { return it }

        events.firstOrNull {
            it.calendarId == alarm.calendarId && it.title == alarm.title && it.start == alarm.eventStart
        }?.let { return it }

        // "This and following" ends the series and starts another under a new id, possibly at a new time.
        if (alarm.key.instanceMs == null) return null
        return events
            .filter {
                it.key.instanceMs != null && it.calendarId == alarm.calendarId && it.title == alarm.title &&
                    it.start.atZone(zone).toLocalDate() == storedDate
            }
            .minByOrNull { Duration.between(alarm.eventStart, it.start).abs() }
    }

    /** The rows that replace [alarm]; empty deletes it. A new row has id 0. */
    @Suppress("ReturnCount")
    fun apply(
        alarm: EventAlarm,
        event: AgendaEvent?,
        now: Instant,
        label: (title: String?, start: Instant) -> String,
    ): List<EventAlarm> {
        if (alarm.state == AlarmState.REMOVE) return listOf(alarm)

        if (event == null) {
            return when (alarm.state) {
                AlarmState.IN_CLOCK -> listOf(alarm.copy(state = AlarmState.REMOVE, reason = RemovalReason.CANCELLED))
                AlarmState.WAITING, AlarmState.DROPPED -> emptyList()
                AlarmState.REMOVE -> listOf(alarm)
            }
        }

        val current = alarm.copy(key = event.key, calendarId = event.calendarId, title = event.title)
        if (event.start == alarm.eventStart) {
            return when (alarm.state) {
                AlarmState.WAITING -> listOf(current.copy(label = label(event.title, event.start)))
                AlarmState.IN_CLOCK, AlarmState.DROPPED -> listOf(current)
                AlarmState.REMOVE -> listOf(alarm)
            }
        }

        return when (alarm.state) {
            AlarmState.WAITING -> listOf(follow(current, event, now, label))
            // A fixed time stays in the clock; only a before-start alarm follows the event.
            AlarmState.IN_CLOCK -> if (alarm.rule is AlarmRule.At) {
                listOf(current.copy(eventStart = event.start))
            } else {
                listOf(
                    alarm.copy(state = AlarmState.REMOVE, reason = RemovalReason.MOVED),
                    fresh(current, event, now, label),
                )
            }
            AlarmState.DROPPED -> listOf(current.copy(eventStart = event.start))
            AlarmState.REMOVE -> listOf(alarm)
        }
    }

    /** An existing waiting row that follows a move, dropped instead when its new time has already passed. */
    private fun follow(
        alarm: EventAlarm,
        event: AgendaEvent,
        now: Instant,
        label: (title: String?, start: Instant) -> String,
    ): EventAlarm = when (val rule = alarm.rule) {
        is AlarmRule.BeforeStart -> {
            val at = AlarmRules.alarmAt(rule, event.start)
            val followed = alarm.copy(eventStart = event.start, at = at, label = label(event.title, event.start))
            if (AlarmRules.canSave(at, now)) followed else followed.copy(state = AlarmState.DROPPED)
        }

        is AlarmRule.At -> alarm.copy(eventStart = event.start, label = label(event.title, event.start))
    }

    /** A new waiting row for a moved occurrence whose previous alarm was already in the clock. */
    private fun fresh(
        template: EventAlarm,
        event: AgendaEvent,
        now: Instant,
        label: (title: String?, start: Instant) -> String,
    ): EventAlarm {
        val waiting = template.copy(
            id = 0,
            eventStart = event.start,
            label = label(event.title, event.start),
            state = AlarmState.WAITING,
            reason = null,
        )
        return when (val rule = template.rule) {
            is AlarmRule.BeforeStart -> {
                val at = AlarmRules.alarmAt(rule, event.start)
                waiting.copy(at = at, state = if (AlarmRules.canSave(at, now)) AlarmState.WAITING else AlarmState.DROPPED)
            }

            is AlarmRule.At -> waiting
        }
    }
}
