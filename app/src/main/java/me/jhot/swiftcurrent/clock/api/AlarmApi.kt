package me.jhot.swiftcurrent.clock.api

import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.Occurrence
import me.jhot.swiftcurrent.clock.Phase
import me.jhot.swiftcurrent.clock.Rule
import me.jhot.swiftcurrent.clock.Schedule
import me.jhot.swiftcurrent.clock.Token
import me.jhot.swiftcurrent.clock.store.AlarmStore
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

private const val TAG = "AlarmApi"

/**
 * The most alarms other apps can make: each stored alarm arms several system alarms, and Android allows an app 500.
 */
const val MAX_ALARMS = 100

/** How far ahead an upcoming alarm can be dismissed, as in Clock. */
val DISMISS_AHEAD: Duration = Duration.ofDays(1)

/** The alarm process's own actions on an occurrence; the launcher never changes alarm state itself. */
interface AlarmActions {
    fun stopRinging(token: Token)
    fun stopSnoozed(token: Token)
    fun skipUpcoming(token: Token)
    fun snooze(token: Token)
}

sealed interface ApiResult {
    /** [ringsAt] null if the alarm never rings (it should not happen for a new one). */
    data class Set(val alarm: Alarm, val ringsAt: Instant?) : ApiResult

    /** A create without skip UI: nothing is saved; the editor opens with [alarm] for the owner to save or not. */
    data class Confirm(val alarm: Alarm) : ApiResult

    data object Shown : ApiResult
    data class Dismissed(val count: Int) : ApiResult
    data class Snoozed(val count: Int) : ApiResult

    /** Several alarms match: the owner has to pick one. */
    data class Ambiguous(val alarms: List<Alarm>) : ApiResult
    data object NoMatch : ApiResult
    data class Refused(val reason: String) : ApiResult
}

/**
 * The launcher's side of the AlarmClock intents: it writes the alarm store and asks the alarm process to act, as
 * [me.jhot.swiftcurrent.clock.events.EventAlarms] does.
 *
 * A create without skip UI saves nothing: [ApiResult.Confirm] has the caller open the editor with it. Show changes
 * nothing; the caller opens the list. A dismiss matching several alarms does nothing and is logged.
 */
class AlarmApi(
    private val store: AlarmStore,
    /** Asks the alarm process to bring every alarm up to date with the store. */
    private val reconcile: () -> Unit,
    private val actions: AlarmActions,
    private val now: () -> Instant,
    private val zone: () -> ZoneId,
) {
    private val lock = Mutex()

    suspend fun handle(request: ApiRequest): ApiResult = lock.withLock {
        when (request) {
            is ApiRequest.Create -> create(request)
            ApiRequest.Show -> ApiResult.Shown
            is ApiRequest.Dismiss -> dismiss(request.search)
            is ApiRequest.Snooze -> snooze(request.minutes)
            is ApiRequest.Invalid -> ApiResult.Refused(request.reason)
        }
    }

    private suspend fun create(request: ApiRequest.Create): ApiResult {
        val alarm = request.alarm
        val now = now()
        val zone = zone()
        val all = store.readAll()
        if (!request.skipUi) {
            return if (all.size >= MAX_ALARMS) ApiResult.Refused("too many alarms") else ApiResult.Confirm(alarm)
        }
        // Clock's way too: the same time, days and label again turns that alarm back on rather than adding a copy.
        val match = all.firstOrNull { it.first.sameSettingAs(alarm) }
        if (match == null) {
            if (all.size >= MAX_ALARMS) return ApiResult.Refused("too many alarms")
            val id = store.save(alarm)
            reconcile()
            return ApiResult.Set(alarm.copy(id = id), Schedule.nextRing(alarm.rule, now, zone))
        }
        val (same, occ) = match
        val next = Schedule.nextRing(same.rule, now, zone)
        // Already set: a save would bump its revision, and a new rule would lose a pause or end a ring under way.
        if (same.enabled && !same.dropped && (occ != null || next != null)) return ApiResult.Set(same, occ?.ringsAt ?: next)
        val rule = when (val r = same.rule) {
            is Rule.Once -> Schedule.oneOff(r.time, now, zone)
            else -> r
        }
        // An extra the caller left out is not a request for the default: the owner's own sound stays.
        val enabled = same.copy(
            enabled = true,
            rule = rule,
            vibrate = if (request.setsVibrate) alarm.vibrate else same.vibrate,
            ringtone = if (request.setsRingtone) alarm.ringtone else same.ringtone,
        )
        store.save(enabled)
        reconcile()
        return ApiResult.Set(enabled, Schedule.nextRing(rule, now, zone))
    }

    private suspend fun dismiss(search: Search): ApiResult {
        val now = now()
        val set = setAlarms()
        val matched = matching(search, set, zone())
        // Only what can be dismissed counts: an alarm days away is no choice to offer.
        val dismissable = matched.filter { (_, occ) -> !occ.isWaiting || occ.ringsAt <= now.plus(DISMISS_AHEAD) }
        if (dismissable.isEmpty()) {
            if (matched.isNotEmpty()) Log.i(TAG, "dismiss: the alarm is more than $DISMISS_AHEAD ahead")
            return ApiResult.NoMatch
        }
        if (search != Search.All && dismissable.size > 1) {
            Log.i(TAG, "dismiss matches ${dismissable.size} alarms; choosing one is not there yet")
            return ApiResult.Ambiguous(dismissable.map { it.first })
        }
        for ((_, occ) in dismissable) {
            when (occ.phase) {
                Phase.RINGING -> actions.stopRinging(occ.token)
                Phase.SNOOZED -> actions.stopSnoozed(occ.token)
                Phase.WAITING, Phase.NOT_SCHEDULED -> actions.skipUpcoming(occ.token)
            }
        }
        return ApiResult.Dismissed(dismissable.size)
    }

    private suspend fun snooze(minutes: Int?): ApiResult {
        val ringing = setAlarms().filter { it.second.phase == Phase.RINGING }
        if (ringing.isEmpty()) return ApiResult.NoMatch
        // The engine snoozes for the owner's length; a caller's own length is not honoured yet.
        if (minutes != null) Log.i(TAG, "snooze for $minutes min asked; snoozing for the set length")
        ringing.forEach { actions.snooze(it.second.token) }
        return ApiResult.Snoozed(ringing.size)
    }

    /** The alarms that are on and have an occurrence, in store order. */
    private suspend fun setAlarms(): List<Pair<Alarm, Occurrence>> = store.readAll().mapNotNull { (alarm, occ) ->
        if (alarm.enabled && !alarm.dropped && occ != null) alarm to occ else null
    }

    private val Occurrence.isWaiting get() = phase == Phase.WAITING || phase == Phase.NOT_SCHEDULED

    private fun matching(search: Search, set: List<Pair<Alarm, Occurrence>>, zone: ZoneId) = when (search) {
        Search.Unspecified -> set.filter { it.second.phase == Phase.RINGING }.ifEmpty { set }
        is Search.Time -> set.filter { (alarm, occ) -> wallTime(alarm, occ, zone) == search.time }
        is Search.Label -> set.filter { it.first.label.trim().equals(search.label, ignoreCase = true) }
        Search.Next -> {
            val upcoming = set.filter { it.second.phase != Phase.RINGING }
            val first = upcoming.minOfOrNull { it.second.ringsAt }
            upcoming.filter { it.second.ringsAt == first }
        }
        Search.All -> set
    }

    /** The time the owner set; for an event alarm, the time of day it rings. */
    private fun wallTime(alarm: Alarm, occ: Occurrence, zone: ZoneId): LocalTime = when (val rule = alarm.rule) {
        is Rule.Once -> rule.time
        is Rule.Weekly -> rule.time
        else -> occ.scheduledFor.atZone(zone).toLocalTime()
    }

    private fun Alarm.sameSettingAs(other: Alarm): Boolean {
        if (label != other.label) return false
        val mine = rule
        val theirs = other.rule
        return when {
            // A one-off dated later than the request is the owner's own dated alarm, not this one again.
            mine is Rule.Once && theirs is Rule.Once -> mine.time == theirs.time && mine.date <= theirs.date
            mine is Rule.Weekly && theirs is Rule.Weekly -> mine.time == theirs.time && mine.days == theirs.days
            else -> false
        }
    }
}
