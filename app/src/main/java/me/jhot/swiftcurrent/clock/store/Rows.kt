package me.jhot.swiftcurrent.clock.store

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.jhot.swiftcurrent.alarms.OccurrenceKey
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Settings
import me.jhot.swiftcurrent.clock.VolumeButtons
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

// Instants are stored as ISO text, not millis: a token or a compare-and-swap must match to the nanosecond.

/** [kind] says which of the other columns the rule uses. */
data class RuleColumns(
    val kind: String,
    val timeNanos: Long? = null,
    val date: Long? = null,
    /** Bit 0 is Monday. */
    val days: Int? = null,
    val pauseStart: Long? = null,
    val pauseEnd: Long? = null,
    val minutes: Int? = null,
    val fixedAt: String? = null,
    @Embedded(prefix = "event_") val event: EventColumns? = null,
)

data class EventColumns(
    val seriesId: Long,
    val instanceMs: Long?,
    val calendarId: Long,
    val title: String?,
    val start: String,
)

@Entity(tableName = "alarm", indices = [Index("legacyId", unique = true)])
data class AlarmRow(
    @PrimaryKey(autoGenerate = true) val id: Long,
    /** The id of the old row this was imported from, so each is imported once. Not part of [Alarm]. */
    val legacyId: Long?,
    @Embedded val rule: RuleColumns,
    val label: String,
    val enabled: Boolean,
    val vibrate: Boolean,
    val ringtone: String?,
    val revision: Int,
    val dropped: Boolean,
)

@Entity(tableName = "occurrence")
data class OccurrenceRow(
    @PrimaryKey val alarmId: Long,
    val revision: Int,
    val scheduledFor: String,
    val phase: String,
    val ringsAt: String,
    val deadline: String?,
    val lastDone: String?,
)

/** The single row, [id] 0. */
@Entity(tableName = "settings")
data class SettingsRow(
    @PrimaryKey val id: Int,
    val silenceAfterMs: Long,
    val snoozeMs: Long,
    val crescendoMs: Long,
    val volumeButtons: String,
    val weekStart: Int,
)

private const val ONCE = "ONCE"
private const val WEEKLY = "WEEKLY"
private const val EVENT_OFFSET = "EVENT_OFFSET"
private const val EVENT_FIXED = "EVENT_FIXED"

fun Alarm.toRow(legacyId: Long? = null) =
    AlarmRow(id, legacyId, rule.toColumns(), label, enabled, vibrate, ringtone, revision, dropped)

fun AlarmRow.toAlarm() = Alarm(id, rule.toRule(), label, enabled, vibrate, ringtone, revision, dropped)

private fun Rule.toColumns() = when (this) {
    is Rule.Once -> RuleColumns(ONCE, timeNanos = time.toNanoOfDay(), date = date.toEpochDay())
    is Rule.Weekly -> RuleColumns(
        WEEKLY,
        timeNanos = time.toNanoOfDay(),
        days = days.fold(0) { bits, day -> bits or (1 shl day.ordinal) },
        pauseStart = pause?.start?.toEpochDay(),
        pauseEnd = pause?.endInclusive?.toEpochDay(),
    )
    is Rule.EventOffset -> RuleColumns(EVENT_OFFSET, minutes = minutes, event = event.toColumns())
    is Rule.EventFixed -> RuleColumns(EVENT_FIXED, fixedAt = at.toString(), event = event.toColumns())
}

private fun RuleColumns.toRule(): Rule = when (kind) {
    ONCE -> Rule.Once(LocalTime.ofNanoOfDay(timeNanos!!), LocalDate.ofEpochDay(date!!))
    WEEKLY -> Rule.Weekly(
        LocalTime.ofNanoOfDay(timeNanos!!),
        DayOfWeek.entries.filter { days!! and (1 shl it.ordinal) != 0 }.toSet(),
        pauseStart?.let { LocalDate.ofEpochDay(it)..LocalDate.ofEpochDay(pauseEnd!!) },
    )
    EVENT_OFFSET -> Rule.EventOffset(minutes!!, event!!.toLink())
    EVENT_FIXED -> Rule.EventFixed(Instant.parse(fixedAt!!), event!!.toLink())
    else -> error("unknown rule kind $kind")
}

private fun EventLink.toColumns() = EventColumns(key.seriesId, key.instanceMs, calendarId, title, start.toString())

private fun EventColumns.toLink() =
    EventLink(OccurrenceKey(seriesId, instanceMs), calendarId, title, Instant.parse(start))

fun Occurrence.toRow() = OccurrenceRow(
    alarmId, revision, scheduledFor.toString(), phase.name, ringsAt.toString(), deadline?.toString(), lastDone?.toString(),
)

fun OccurrenceRow.toOccurrence() = Occurrence(
    alarmId,
    revision,
    Instant.parse(scheduledFor),
    Phase.valueOf(phase),
    Instant.parse(ringsAt),
    deadline?.let(Instant::parse),
    lastDone?.let(Instant::parse),
)

fun Settings.toRow() = SettingsRow(
    0, silenceAfter.toMillis(), snooze.toMillis(), crescendo.toMillis(), volumeButtons.name, weekStart.value,
)

fun SettingsRow.toSettings() = Settings(
    Duration.ofMillis(silenceAfterMs),
    Duration.ofMillis(snoozeMs),
    Duration.ofMillis(crescendoMs),
    VolumeButtons.valueOf(volumeButtons),
    DayOfWeek.of(weekStart),
)
