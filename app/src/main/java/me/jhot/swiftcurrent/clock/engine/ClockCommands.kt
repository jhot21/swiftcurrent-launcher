package me.jhot.swiftcurrent.clock.engine

import android.content.Context
import android.content.Intent

/** How the launcher process asks the alarm process to act; only the alarm process changes alarm state. */
object ClockCommands {
    const val ACTION_RECONCILE = "me.jhot.swiftcurrent.clock.RECONCILE"

    /** From the upcoming notice's Dismiss; the data URI names the occurrence. */
    const val ACTION_SKIP_UPCOMING = "me.jhot.swiftcurrent.clock.SKIP_UPCOMING"

    /** From the snoozed notice's Stop; the data URI names the occurrence. */
    const val ACTION_STOP = "me.jhot.swiftcurrent.clock.STOP"

    /** Brings every alarm up to date with the store and the clock. */
    fun reconcile(context: Context) {
        context.sendBroadcast(Intent(ACTION_RECONCILE).setClass(context, CommandReceiver::class.java))
    }
}
