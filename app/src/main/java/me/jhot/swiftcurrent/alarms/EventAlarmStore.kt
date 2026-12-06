package me.jhot.swiftcurrent.alarms

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.core.db.EventAlarmDao
import me.jhot.swiftcurrent.core.db.EventAlarmRow
import java.time.Instant

interface EventAlarmStore {
    val all: Flow<List<EventAlarm>>
    suspend fun read(): List<EventAlarm>

    /** Inserts when the id is 0 (or no longer there), else updates; returns the row's id. */
    suspend fun save(alarm: EventAlarm): Long
    suspend fun delete(id: Long)
}

class RoomEventAlarmStore(private val dao: EventAlarmDao) : EventAlarmStore {
    override val all: Flow<List<EventAlarm>> = dao.all().map { rows -> rows.map(::alarm) }

    override suspend fun read() = dao.read().map(::alarm)

    override suspend fun save(alarm: EventAlarm): Long {
        val inserted = dao.upsert(row(alarm))
        return if (inserted > 0) inserted else alarm.id
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    private fun row(a: EventAlarm) = EventAlarmRow(
        id = a.id, seriesId = a.key.seriesId, instanceMs = a.key.instanceMs, calendarId = a.calendarId, title = a.title,
        eventStart = a.eventStart.toEpochMilli(),
        ruleMinutes = (a.rule as? AlarmRule.BeforeStart)?.minutes,
        ruleAt = (a.rule as? AlarmRule.At)?.instant?.toEpochMilli(),
        at = a.at.toEpochMilli(), label = a.label, state = a.state.name, reason = a.reason?.name,
    )

    private fun alarm(r: EventAlarmRow) = EventAlarm(
        id = r.id, key = OccurrenceKey(r.seriesId, r.instanceMs), calendarId = r.calendarId, title = r.title,
        eventStart = Instant.ofEpochMilli(r.eventStart),
        rule = r.ruleMinutes?.let { AlarmRule.BeforeStart(it) } ?: AlarmRule.At(Instant.ofEpochMilli(r.ruleAt ?: r.at)),
        at = Instant.ofEpochMilli(r.at), label = r.label, state = AlarmState.valueOf(r.state),
        reason = r.reason?.let(RemovalReason::valueOf),
    )
}
