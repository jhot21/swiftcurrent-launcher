package me.jhot.swiftcurrent.agenda

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.provider.CalendarContract
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import me.jhot.swiftcurrent.clock.OccurrenceKey
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private const val TAG = "CalendarRepository"

/**
 * One occurrence of a calendar event. For an all-day event [start] and [end] are LOCAL midnights
 * ([end] exclusive), already converted from the provider's UTC midnights by [AgendaMapper].
 */
data class AgendaEvent(
    val title: String?,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val location: String?,
    val calendarColor: Int,
    val calendarId: Long,
    val eventId: Long = 0,
    /**
     * Which occurrence this is. A one-off is known by its event id alone; a repeating one, or an edited occurrence
     * of a series, by its series and the instance start the series gave it.
     */
    val key: OccurrenceKey = OccurrenceKey(eventId, null),
    /**
     * A durable id for hiding: the iCalendar uid, else the sync id of the series, else the row id. Row ids churn on
     * resync, the others survive it. Set only by [AgendaMapper.fromRow].
     */
    val hideId: String = "r:$eventId",
)

/** A calendar the owner can switch on or off in settings. */
data class CalendarInfo(val id: Long, val name: String, val color: Int, val accountName: String)

sealed interface CalendarAccess {
    data class Granted(val events: List<AgendaEvent>) : CalendarAccess

    /** Calendar permission is missing or was revoked; the agenda block is hidden. */
    data object Denied : CalendarAccess
}

interface CalendarRepository {
    /** Blocking provider query: callers run it off the main thread. [enabled] null means every calendar. */
    fun load(now: Instant, days: Int, enabled: Set<Long>?): CalendarAccess

    fun calendars(): List<CalendarInfo>

    /**
     * One event's description, or null when it has none or cannot be read. Blocking. Read per event, so the agenda
     * and the year-long search read never carry every description.
     */
    fun description(eventId: Long): String? = null

    /**
     * Every occurrence from [now] for [days] with what search needs to choose among them. Blocking, like [load];
     * empty when the permission is missing.
     */
    fun occurrences(now: Instant, days: Int, enabled: Set<Long>?): List<EventOccurrence> = emptyList()

    /**
     * Every occurrence between [from] and [to] in every calendar, for the alarm calendar check: cancelled rows are left
     * out and declined ones kept. Blocking, like [load]; null means the read failed in any way and nothing should be
     * changed. Needs no credential-protected storage, so the alarm process may call it, once the user is unlocked.
     */
    fun alarmEvents(from: Instant, to: Instant): List<AgendaEvent>? = null

    /** Emits whenever the calendar provider says something changed. */
    val changes: Flow<Unit> get() = emptyFlow()
}

/** Pure row handling, kept apart from the cursor so the all-day quirk is testable. */
object AgendaMapper {
    private val utc: ZoneId = ZoneId.of("UTC")

    /**
     * Timed rows keep their instants. An all-day row's BEGIN and END are midnights in UTC whatever the
     * device zone, so they are read as dates and re-anchored to local midnights (END is exclusive);
     * taking them as instants would put the event on the previous evening west of Greenwich.
     */
    @Suppress("LongParameterList")
    fun fromRow(
        eventId: Long,
        title: String?,
        beginMs: Long,
        endMs: Long,
        allDay: Boolean,
        location: String?,
        color: Int,
        calendarId: Long,
        zone: ZoneId,
        originalId: Long? = null,
        originalInstanceMs: Long? = null,
        rrule: String? = null,
        rdate: String? = null,
        uid: String? = null,
        syncId: String? = null,
        originalSyncId: String? = null,
    ): AgendaEvent {
        var start = Instant.ofEpochMilli(beginMs)
        var end = Instant.ofEpochMilli(endMs)
        if (allDay) {
            val first = start.atZone(utc).toLocalDate()
            val after = end.atZone(utc).toLocalDate().let { if (it.isAfter(first)) it else first.plusDays(1) }
            start = first.atStartOfDay(zone).toInstant()
            end = after.atStartOfDay(zone).toInstant()
        }
        return AgendaEvent(
            title = title?.takeIf { it.isNotBlank() },
            start = start, end = end, allDay = allDay,
            location = location?.takeIf { it.isNotBlank() },
            calendarColor = color, calendarId = calendarId, eventId = eventId,
            key = key(eventId, beginMs, originalId, originalInstanceMs, rrule, rdate),
            hideId = hideId(eventId, uid, syncId, originalSyncId),
        )
    }

    private fun hideId(eventId: Long, uid: String?, syncId: String?, originalSyncId: String?): String {
        // An edited instance with no uid and no sync ids falls back to its own row id, so hiding its series does not catch it (accepted limit).
        val u = uid?.takeIf { it.isNotBlank() }
        val s = (originalSyncId?.takeIf { it.isNotBlank() }) ?: syncId?.takeIf { it.isNotBlank() }
        return when {
            u != null -> "u:$u"
            s != null -> "s:$s"
            else -> "r:$eventId"
        }
    }

    /**
     * Which occurrence a row is. A repeating series, including an instance edited on its own, keeps its series id and
     * the start the series gave it, so a move still matches; a one-off is known by its id alone. All-day rows key on
     * the raw BEGIN, not the local midnight [fromRow] anchors them to.
     */
    @Suppress("LongParameterList")
    private fun key(
        eventId: Long,
        beginMs: Long,
        originalId: Long?,
        originalInstanceMs: Long?,
        rrule: String?,
        rdate: String?,
    ): OccurrenceKey {
        val repeating = originalId != null || !rrule.isNullOrBlank() || !rdate.isNullOrBlank()
        return if (repeating) OccurrenceKey(originalId ?: eventId, originalInstanceMs ?: beginMs) else OccurrenceKey(eventId, null)
    }

    /** The search view of a row: the event plus the flags [EventOccurrences.select] chooses by. */
    @Suppress("LongParameterList")
    fun occurrence(
        event: AgendaEvent,
        calendarName: String?,
        originalId: Long?,
        rrule: String?,
        rdate: String?,
        status: Int,
        selfStatus: Int,
    ) = EventOccurrence(
        event = event,
        calendarName = calendarName.orEmpty(),
        seriesId = originalId ?: event.eventId,
        recurring = !rrule.isNullOrBlank() || !rdate.isNullOrBlank(),
        declined = selfStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
        cancelled = status == CalendarContract.Events.STATUS_CANCELED,
    )

    /** Null [enabled] keeps everything, an empty set keeps nothing. */
    fun filter(events: List<AgendaEvent>, enabled: Set<Long>?): List<AgendaEvent> =
        if (enabled == null) events else events.filter { it.calendarId in enabled }

    /** The SQL selection for the enabled calendars, or null for no restriction. */
    fun selection(enabled: Set<Long>?): String? = when {
        enabled == null -> null
        // `IN ()` is invalid SQL, and an empty set must show nothing.
        enabled.isEmpty() -> "0"
        else -> "${CalendarContract.Instances.CALENDAR_ID} IN (${enabled.sorted().joinToString(",")})"
    }
}

class ContentResolverCalendarRepository(
    context: Context,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** How the observer is attached; a test stands in for a resolver that refuses it. */
    private val registerObserver: (ContentResolver, ContentObserver) -> Unit = { r, o ->
        r.registerContentObserver(CalendarContract.CONTENT_URI, true, o)
    },
) : CalendarRepository {
    private val resolver = context.applicationContext.contentResolver

    override fun load(now: Instant, days: Int, enabled: Set<Long>?): CalendarAccess = try {
        // The selection already restricts the rows; filtering again is a cheap guard so a provider that
        // ignores it cannot leak a calendar the owner switched off. It also keeps the provider test honest,
        // since its fake does not apply SQL.
        CalendarAccess.Granted(AgendaMapper.filter(read(now, days, enabled, INSTANCE_COLUMNS, ::event), enabled).sortedBy { it.start })
    } catch (e: SecurityException) {
        CalendarAccess.Denied
    }

    override fun occurrences(now: Instant, days: Int, enabled: Set<Long>?): List<EventOccurrence> = try {
        read(now, days, enabled, SEARCH_COLUMNS, ::occurrence).filter { enabled == null || it.event.calendarId in enabled }
    } catch (e: SecurityException) {
        emptyList()
    }

    override fun alarmEvents(from: Instant, to: Instant): List<AgendaEvent>? = try {
        // STATUS is needed to drop cancellations, so this reads the search columns; the extras are ignored.
        instances(from.toEpochMilli(), to.toEpochMilli(), null, SEARCH_COLUMNS)?.use { c ->
            val z = zone()
            val rows = mutableListOf<AgendaEvent>()
            while (c.moveToNext()) {
                if (c.getInt(16) != CalendarContract.Events.STATUS_CANCELED) rows += event(c, z)
            }
            rows
        }
    } catch (e: RuntimeException) {
        // Any failure, a refusal or a cursor that dies part way, says nothing about the events: a short list would
        // read as cancellations.
        Log.w(TAG, "alarm read failed", e)
        null
    }

    override fun description(eventId: Long): String? = try {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        resolver.query(uri, arrayOf(CalendarContract.Events.DESCRIPTION), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null }
    } catch (e: SecurityException) {
        null
    }

    override val changes: Flow<Unit> = callbackFlow {
        // No handler: the callback runs on the notifying thread, which is all trySend needs.
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            registerObserver(resolver, observer)
        } catch (e: SecurityException) {
            // Without READ_CALENDAR the provider refuses even an observer. There is nothing to watch, and a flow
            // that threw here would take down whoever collects it (search, on every open).
            close()
            return@callbackFlow
        }
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    /** The one Instances read, so the agenda and search cannot drift apart. Throws [SecurityException] when access is missing. */
    private fun <T> read(now: Instant, days: Int, enabled: Set<Long>?, columns: Array<String>, map: (Cursor, ZoneId) -> T): List<T> {
        if (enabled != null && enabled.isEmpty()) return emptyList()
        // A day of slack before now: an all-day event's UTC midnights can fall outside a tight window in
        // negative-offset zones, and in-progress events must come back.
        val z = zone()
        val rows = mutableListOf<T>()
        instances(now.minus(1, ChronoUnit.DAYS).toEpochMilli(), now.plus(days.toLong(), ChronoUnit.DAYS).toEpochMilli(), enabled, columns)
            ?.use { c -> while (c.moveToNext()) rows += map(c, z) }
        return rows
    }

    /** The Instances cursor for a millisecond window, or null when the provider has none. Throws [SecurityException]. */
    private fun instances(fromMs: Long, toMs: Long, enabled: Set<Long>?, columns: Array<String>): Cursor? {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(fromMs.toString()).appendPath(toMs.toString()).build()
        return resolver.query(uri, columns, AgendaMapper.selection(enabled), null, CalendarContract.Instances.BEGIN)
    }

    private fun event(c: Cursor, zone: ZoneId) = AgendaMapper.fromRow(
        eventId = c.getLong(0), title = c.getString(1), beginMs = c.getLong(2), endMs = c.getLong(3),
        allDay = c.getInt(4) != 0, location = c.getString(5), color = c.getInt(6), calendarId = c.getLong(7),
        zone = zone,
        originalId = if (c.isNull(8)) null else c.getLong(8),
        originalInstanceMs = if (c.isNull(9)) null else c.getLong(9),
        rrule = c.getString(10), rdate = c.getString(11),
        uid = c.getString(12), syncId = c.getString(13), originalSyncId = c.getString(14),
    )

    private fun occurrence(c: Cursor, zone: ZoneId) = AgendaMapper.occurrence(
        event = event(c, zone), calendarName = c.getString(15), originalId = if (c.isNull(8)) null else c.getLong(8),
        rrule = c.getString(10), rdate = c.getString(11), status = c.getInt(16), selfStatus = c.getInt(17),
    )

    override fun calendars(): List<CalendarInfo> = try {
        val out = mutableListOf<CalendarInfo>()
        resolver.query(CalendarContract.Calendars.CONTENT_URI, CALENDAR_COLUMNS, null, null, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
            ?.use { c ->
                while (c.moveToNext()) out += CalendarInfo(c.getLong(0), c.getString(1).orEmpty(), c.getInt(2), c.getString(3).orEmpty())
            }
        out
    } catch (e: SecurityException) {
        emptyList()
    }

    private companion object {
        val INSTANCE_COLUMNS = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_COLOR, CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.ORIGINAL_ID, CalendarContract.Instances.ORIGINAL_INSTANCE_TIME,
            CalendarContract.Instances.RRULE, CalendarContract.Instances.RDATE,
            // The provider exposes the event's own ids on Instances (checked on a device), for hiding.
            CalendarContract.Events.UID_2445, CalendarContract.Events._SYNC_ID, CalendarContract.Events.ORIGINAL_SYNC_ID,
        )

        // Indices 15 and up are read by occurrence() and alarmEvents() only.
        val SEARCH_COLUMNS = INSTANCE_COLUMNS + arrayOf(
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.STATUS,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
        val CALENDAR_COLUMNS = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR, CalendarContract.Calendars.ACCOUNT_NAME,
        )
    }
}
