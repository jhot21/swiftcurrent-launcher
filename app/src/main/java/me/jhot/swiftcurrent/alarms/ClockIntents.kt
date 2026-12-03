package me.jhot.swiftcurrent.alarms

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import java.time.Instant
import java.time.ZoneId

/** What is asked of the clock app, and the way back from it. */
object ClockIntents {
    /** Marks the launcher's own return, so it is not taken for a Home press. */
    const val EXTRA_FROM_CLOCK = "me.jhot.swiftcurrent.FROM_CLOCK"

    /** One-off and without UI: the clock app deletes such an alarm once it has been stopped. */
    fun set(at: Instant, label: String, zone: ZoneId): Intent {
        val time = at.atZone(zone)
        return Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, time.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, time.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    }

    fun dismiss(label: String): Intent =
        Intent(AlarmClock.ACTION_DISMISS_ALARM)
            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)

    fun returnHome(context: Context): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setPackage(context.packageName)
            .putExtra(EXTRA_FROM_CLOCK, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
