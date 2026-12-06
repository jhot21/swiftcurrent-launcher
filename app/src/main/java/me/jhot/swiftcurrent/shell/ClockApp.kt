package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.AlarmClock

/**
 * The phone's own clock app, for a long press on the time and for anything else that hands the owner over to it.
 * Swiftcurrent answers the clock intents itself, so the app is found by who else handles `SHOW_ALARMS`, and is opened
 * by its launcher entry: Clock guards its alarm list with a permission Swiftcurrent no longer holds, and a launcher
 * entry needs none.
 */
object ClockApp {
    /** The clock app's launcher entry, preferring one that came with the system; null if there is none. Blocking. */
    fun intent(pm: PackageManager, own: String): Intent? {
        val handlers = pm.queryIntentActivities(Intent(AlarmClock.ACTION_SHOW_ALARMS), PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo }
            .filter { it.packageName != own }
            .sortedByDescending { (it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
        return handlers.asSequence()
            .map { it.packageName }
            .distinct()
            .firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
