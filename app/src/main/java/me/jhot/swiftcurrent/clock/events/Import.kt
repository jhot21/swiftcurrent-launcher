package me.jhot.swiftcurrent.clock.events

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.EventLink
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.OccurrenceKey
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.store.AlarmStore
import me.jhot.swiftcurrent.core.db.EventAlarmDao
import me.jhot.swiftcurrent.core.db.EventAlarmRow
import java.time.Instant

private const val TAG = "AlarmImport"

/**
 * Moves the event alarms the Clock handoff kept in the launcher's database into the alarm store. Runs in the
 * launcher process, whose database is credential-protected, so only once the user is unlocked.
 *
 * - A waiting row becomes an alarm with a waiting occurrence at its old time, never one worked out again from now:
 *   overdue, it rings or is reported missed like any other.
 * - A dropped row becomes a dropped alarm, so the agenda still explains it.
 * - A row already handed to Clock rings from Clock, and is let go.
 * - A row whose Clock alarm was still to be dismissed is named in a notification ([stillInClock]), since nothing
 *   here dismisses it any more. While notifications cannot be shown, the row is kept and tried again.
 *
 * Each old row is deleted only after its import committed, and an import is once per old row, so a run cut off
 * anywhere can simply run again. Any failure leaves the row for the next trigger.
 */
class Import(
    private val old: EventAlarmDao,
    private val store: AlarmStore,
    private val unlocked: () -> Boolean,
    /** The label for an event with no title. */
    private val untitled: String,
    /** Tells the owner; false when it could not be shown (notifications off), so the row is kept for later. */
    private val stillInClock: (legacyId: Long, label: String) -> Boolean,
    /** Asks the alarm process to set what was imported. */
    private val reconcile: () -> Unit,
) {
    private val mutex = Mutex()

    suspend fun run() = mutex.withLock {
        if (!unlocked()) return@withLock
        val rows = try {
            old.read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "old alarms unreadable; trying again at the next trigger", e)
            return@withLock
        }
        var imported = false
        for (row in rows) {
            try {
                if (move(row)) imported = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "old alarm ${row.id} not imported; kept for the next trigger", e)
            }
        }
        if (imported) reconcile()
    }

    /** True when an alarm was added. */
    private suspend fun move(row: EventAlarmRow): Boolean {
        val added = when (row.state) {
            WAITING -> {
                val at = Instant.ofEpochMilli(row.at)
                store.importAlarm(row.id, alarm(row, dropped = false), Occurrence(0, 0, at, Phase.WAITING, ringsAt = at))
                true
            }
            DROPPED -> {
                store.importAlarm(row.id, alarm(row, dropped = true), null)
                true
            }
            IN_CLOCK -> false
            REMOVE -> {
                // The row is the only record of that Clock alarm: it goes only once the owner has been told.
                if (!stillInClock(row.id, row.label)) return false
                false
            }
            else -> {
                Log.w(TAG, "old alarm ${row.id} has unknown state ${row.state}; left alone")
                return false
            }
        }
        old.delete(row.id)
        return added
    }

    private fun alarm(row: EventAlarmRow, dropped: Boolean): Alarm {
        val link = EventLink(OccurrenceKey(row.seriesId, row.instanceMs), row.calendarId, row.title, Instant.ofEpochMilli(row.eventStart))
        // The stored instant, not the rule's own one, so the alarm rings exactly where the old row said.
        val rule = row.ruleMinutes?.let { Rule.EventOffset(it, link) } ?: Rule.EventFixed(Instant.ofEpochMilli(row.at), link)
        return Alarm(0, rule, row.title?.takeIf { it.isNotBlank() } ?: untitled, enabled = true, dropped = dropped)
    }

    private companion object {
        const val WAITING = "WAITING"
        const val DROPPED = "DROPPED"
        const val IN_CLOCK = "IN_CLOCK"
        const val REMOVE = "REMOVE"
    }
}
