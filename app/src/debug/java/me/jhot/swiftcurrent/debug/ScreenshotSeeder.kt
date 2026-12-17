package me.jhot.swiftcurrent.debug

import me.jhot.swiftcurrent.agenda.CalendarAccess
import me.jhot.swiftcurrent.agenda.CalendarRepository
import me.jhot.swiftcurrent.clock.events.EventAlarms
import me.jhot.swiftcurrent.clock.events.EventTiming
import me.jhot.swiftcurrent.core.Backup
import me.jhot.swiftcurrent.core.ImportResult
import me.jhot.swiftcurrent.core.LauncherStore
import java.time.Instant

/** What the README screenshots need that adb cannot insert: the launcher's own setup and an event alarm. */
class ScreenshotSeeder(
    private val store: LauncherStore,
    private val calendar: CalendarRepository,
    private val alarms: EventAlarms,
    private val now: () -> Instant,
) {
    suspend fun layout(json: String): Boolean = Backup.restore(json, store) is ImportResult.Ok

    suspend fun alarm(title: String): Boolean {
        val events = (calendar.load(now(), DAYS, null) as? CalendarAccess.Granted)?.events
        val event = events?.firstOrNull { it.title == title } ?: return false
        return alarms.create(event, EventTiming.BeforeStart(MINUTES_BEFORE))
    }

    private companion object {
        const val DAYS = 7
        const val MINUTES_BEFORE = 30
    }
}
